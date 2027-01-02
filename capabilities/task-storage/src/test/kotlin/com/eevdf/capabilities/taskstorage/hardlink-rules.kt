package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.logicgate.LogicGateManifest
import com.eevdf.capabilities.logicgate.LogicGateStart
import com.eevdf.capabilities.tasklinks.LinksStart
import com.eevdf.capabilities.tasklinks.TaskLinksManifest
import com.eevdf.capabilities.taskscheduling.SchedulerStart
import com.eevdf.capabilities.taskscheduling.TaskSchedulingManifest
import com.eevdf.capabilities.taskstorage.scheduling.MEMBERSHIP_SYNTHETIC_PREFIX
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.SlotBoard
import com.eevdf.kernel.supervisor.Supervisor
import java.util.Random

/** The rules of docs/manual/LINK-RULES.md that can be seen in the stored data. The number is the one of that page. */
enum class LinkRule { R1_HOME, R2_ENDS, R3_ONCE, R4_LOOP, R5_START, R6_GROUP, R7_LAG, R9_DELETE, R10_HIDE_ROWS, R13_ARROW_HOST }

/** Everything about places, read at once. */
class Places(val tasks: List<Task>, val hardlinks: List<TaskMembership>, val symlinks: List<TaskLink>, val hide: List<MembershipAcl>) {
    val byId = tasks.associateBy { it.id }

    /** Every place as (group or null, task): the homes and the hardlinks. */
    val edges: List<Pair<String?, String>> = tasks.map { it.parentId to it.id } + hardlinks.map { it.groupId to it.taskId }

    /** The tasks that can be reached from the top list, without the home of [gone]. */
    fun reachable(gone: Set<String>, dead: Set<String> = emptySet()): Set<String> {
        val inside = (tasks.filter { it.id !in gone }.map { it.parentId to it.id } + hardlinks.map { it.groupId to it.taskId }).groupBy({ it.first }, { it.second })
        val seen = HashSet<String>()
        val open = ArrayDeque(inside[null].orEmpty())
        while (open.isNotEmpty()) {
            val id = open.removeLast()
            if (id in dead || !seen.add(id)) continue
            open.addAll(inside[id].orEmpty())
        }
        return seen
    }

    /** The groups below [id], itself too, through homes and hardlinks. */
    fun below(id: String): Set<String> {
        val inside = edges.groupBy({ it.first }, { it.second })
        val seen = HashSet<String>()
        val open = ArrayDeque(listOf(id))
        while (open.isNotEmpty()) { val at = open.removeLast(); if (seen.add(at)) open.addAll(inside[at].orEmpty()) }
        return seen
    }

    /** May [task] get one more place in [group], or its home there? */
    fun mayGo(task: String, group: String?, moves: Boolean = false): Boolean {
        val home = byId.getValue(task).parentId to task
        return group == null || (group !in below(task) && (group to task) !in (if (moves) edges - home else edges))
    }

    fun broken(): Map<LinkRule, String> {
        val out = LinkedHashMap<LinkRule, String>()
        tasks.firstOrNull { it.parentId != null && byId[it.parentId]?.isGroup != true }?.let { out[LinkRule.R1_HOME] = "${it.name} lives in a group that is gone" }
        hardlinks.firstOrNull { it.taskId !in byId || byId[it.groupId]?.isGroup != true }?.let { out[LinkRule.R2_ENDS] = "hardlink of ${byId[it.taskId]?.name} in ${byId[it.groupId]?.name}" }
        edges.groupingBy { it }.eachCount().entries.firstOrNull { it.value > 1 }?.let { out[LinkRule.R3_ONCE] = "${byId[it.key.second]?.name} is ${it.value} times in ${byId[it.key.first]?.name}" }
        tasks.firstOrNull { t -> edges.any { it.first == t.id && t.id in below(it.second) } }?.let { out[LinkRule.R4_LOOP] = "${it.name} is inside itself" }
        val doors = hardlinks.mapTo(HashSet()) { it.id }
        val keys = tasks.mapTo(HashSet()) { MembershipAclKeys.real(it.id) }.apply {
            hardlinks.mapTo(this) { MembershipAclKeys.membership(it.id) }; symlinks.mapTo(this) { MembershipAclKeys.symlink(it.id) }
        }
        hide.firstOrNull { it.membershipId !in doors || it.childKey !in keys }?.let { out[LinkRule.R10_HIDE_ROWS] = "a hide rule for something that is gone" }
        symlinks.firstOrNull { byId[it.hostGroupId]?.isGroup != true }?.let { out[LinkRule.R13_ARROW_HOST] = "a symlink in a group that is gone" }
        return out
    }
}

/**
 * Takes random steps on the real [TaskRepository] and a real database, and looks at the rules after each one. Some steps are not allowed: the
 * repository must refuse those, and only those.
 */
class RandomSteps(private val db: TaskDatabase, private val random: Random) {
    private var now = 1_800_000_000_000L
    private val net = CoreRouter(Supervisor(), BusLog())
    private val clock = object : Clock { override fun nowEpochMillis() = now }
    val repo: TaskRepository
    private var made = 0

    init {
        SchedulerStart(net)
        LinksStart(net)
        LogicGateStart(net, SlotBoard(listOf(LogicGateManifest, TaskSchedulingManifest, TaskLinksManifest)))
        startAccount(db, net, clock)
        repo = TaskRepository(db.taskDao(), db.interruptReturnDao(), db.taskLoadFactorDao(), db.taskLinkDao(), db.taskMembershipDao(), db.membershipAclDao(),
            EventBus(Supervisor(), BusLog()), TaskNews(net), clock, net)
    }

    private val port = net.port(Node("task-storage", "account", "test.kt"))

    suspend fun places() = Places(db.taskDao().getAllTasksForBackup(), db.taskMembershipDao().getAllSync(), db.taskLinkDao().getAllSync(), db.membershipAclDao().getAllSync())

    /** How far each place of [task] is behind (+) the average of its list, by hardlink id, "" for the home. Only places whose list has others. */
    suspend fun lags(task: String): Map<String, Double> {
        val p = places()
        val shown = placedTasks.of(p.tasks.filter { !it.isCompleted && !it.isAsleep }, placedTasks.rows(p.hardlinks, p.symlinks))
        return shown.filter { it.id == task || (it.id.startsWith(MEMBERSHIP_SYNTHETIC_PREFIX) && p.hardlinks.any { m -> MEMBERSHIP_SYNTHETIC_PREFIX + m.id == it.id && m.taskId == task }) }
            .mapNotNull { place ->
                val list = shown.filter { it.parentId == place.parentId }
                if (list.size < 2) null
                else place.id.removePrefix(task).removePrefix(MEMBERSHIP_SYNTHETIC_PREFIX) to (list.sumOf { it.vruntime * it.weight } / list.sumOf { it.weight } - place.vruntime) * place.weight
            }.toMap()
    }

    /** As if [place] had run for a long time. */
    suspend fun push(place: String, vrt: Double) = port.moveVrt(place, vrt, MoveReason.WAKE, now++)

    /** One step. What it did, and the rules it broke. */
    suspend fun step(): Pair<String, Map<LinkRule, String>> {
        val before = places()
        val broken = LinkedHashMap<LinkRule, String>()
        val task = before.tasks.randomOrNull()
        val group = before.tasks.filter { it.isGroup && !it.isCompleted }.randomOrNull()
        val said = when (val kind = random.nextInt(12)) {
            0, 1, 2 -> {
                val new = Task(name = "t${made++}", priority = 1 + random.nextInt(9), timeSliceSeconds = 100_000L, isGroup = random.nextInt(2) == 0, parentId = if (random.nextInt(4) == 0) null else group?.id, createdAt = now)
                repo.insert(new)
                "new ${new.name}"
            }
            3, 4 -> {
                if (task == null || group == null || task.isCompleted) return "nothing" to emptyMap()
                val hide = random.nextInt(4) == 0
                val refusal = repo.createHardlink(task.id, group.id, hide)
                check((refusal == null) == before.mayGo(task.id, group.id)) { "hardlink ${task.name} -> ${group.name}: $refusal" }
                if (refusal != null) return "nothing" to emptyMap()
                val id = places().hardlinks.single { h -> before.hardlinks.none { it.id == h.id } }.id
                // A list with other places of the same task, or that is asleep, has another average.
                if (before.reachesAwake(group.id) && !task.isAsleep) lags(task.id)[id]?.let { if (Math.abs(it) > 1e-3) broken[LinkRule.R5_START] = "starts with lag $it" }
                "hardlink ${task.name} -> ${group.name}"
            }
            5 -> {
                if (task == null || group == null) return "nothing" to emptyMap()
                repo.createSymlink(task.id, group.id); "symlink ${task.name} -> ${group.name}"
            }
            6 -> {
                val to = if (random.nextInt(3) == 0) null else group?.id
                if (task == null || task.isCompleted || to == task.id || to == task.parentId) return "nothing" to emptyMap()
                repo.update(task.copy(parentId = to))
                val moved = db.taskDao().getTaskById(task.id)!!.parentId == to
                check(moved == before.mayGo(task.id, to, moves = true)) { "move ${task.name} -> ${before.byId[to]?.name}: moved = $moved" }
                if (!moved) return "nothing" to emptyMap()
                if ((to == null || before.reachesAwake(to)) && !task.isAsleep) lags(task.id)[""]?.let { if (Math.abs(it) > 1e-3) broken[LinkRule.R5_START] = "starts in its new list with lag $it" }
                "move ${task.name} -> ${before.byId[to]?.name}"
            }
            7 -> {
                if (task == null || random.nextInt(2) == 0) return "nothing" to emptyMap()
                repo.delete(task)
                val right = before.reachable(setOf(task.id))
                val left = places().tasks.mapTo(HashSet()) { it.id }
                if (left != right) broken[LinkRule.R9_DELETE] = "lost ${(right - left).map { before.byId[it]?.name }}, left over ${(left - right).map { before.byId[it]?.name }}"
                // Who lost its home lives now where its oldest hardlink was.
                val after = places()
                for (now in after.tasks) before.byId[now.id]?.takeIf { it.parentId != now.parentId }?.let {
                    val oldest = before.hardlinks.filter { h -> h.taskId == now.id && h.groupId in left }.minWithOrNull(compareBy({ h -> h.createdAt }, { h -> h.id }))
                    if (oldest?.groupId != now.parentId) broken[LinkRule.R9_DELETE] = "${now.name} went to ${before.byId[now.parentId]?.name}, not to its oldest hardlink"
                }
                "delete ${task.name}"
            }
            8 -> {
                val link = before.hardlinks.randomOrNull() ?: return "nothing" to emptyMap()
                repo.deleteHardlink(link.id); "delete hardlink of ${before.byId[link.taskId]?.name}"
            }
            9 -> {
                if (task == null || task.isCompleted || task.isAsleep || !before.reachesAwake(task.id)) return "nothing" to emptyMap()
                val lags = lags(task.id)
                repo.sleepTask(task.id, now + 60_000)
                // Each place follows its own group: who can still be reached from the top list is shown. (What is left in a finished group is not looked at.)
                val done = before.tasks.filter { it.isCompleted }.mapTo(HashSet()) { it.id }
                if (before.tasks.none { !it.isCompleted && it.parentId in done }) {
                    val right = before.reachable(emptySet(), dead = done + task.id)
                    val shown = repo.getActiveTasksSync().mapTo(HashSet()) { it.id }
                    if (shown != right) broken[LinkRule.R6_GROUP] = "hidden ${(right - shown).map { before.byId[it]?.name }}, shown ${(shown - right).map { before.byId[it]?.name }}"
                }
                for (other in before.tasks) if (other.id != task.id && random.nextInt(2) == 0) port.moveVrt(other.id, other.vruntime + random.nextInt(50), MoveReason.WAKE, now)
                now += 120_000
                repo.wakeExpired(now)
                lags(task.id).forEach { (place, lag) -> lags[place]?.let { if (Math.abs(it - lag) > 1e-3) broken[LinkRule.R7_LAG] = "${if (place.isEmpty()) "home" else "hardlink"} slept with lag $it, woke with $lag" } }
                "sleep and wake ${task.name}"
            }
            10 -> {
                if (task == null) return "nothing" to emptyMap()
                if (random.nextInt(4) == 0) { repo.clearCompleted(); "clear the done ones" }
                else if (task.isCompleted) {
                    repo.update(task.copy(isCompleted = false))
                    for ((place, lag) in lags(task.id)) {
                        val group = if (place.isEmpty()) task.parentId else before.hardlinks.single { it.id == place }.groupId
                        if ((group == null || before.reachesAwake(group)) && !task.isAsleep && Math.abs(lag) > 1e-3) broken[LinkRule.R5_START] = "${if (place.isEmpty()) "home" else "hardlink"} is not done any more and starts with lag $lag"
                    }
                    "not done ${task.name}"
                }
                else { repo.markCompleted(task); "done ${task.name}" }
            }
            else -> {
                val door = before.hardlinks.randomOrNull() ?: return "nothing" to emptyMap()
                val inside = before.tasks.filter { it.parentId == door.taskId }.map { MembershipAclKeys.real(it.id) } + before.hardlinks.filter { it.groupId == door.taskId }.map { MembershipAclKeys.membership(it.id) } +
                    before.symlinks.filter { it.hostGroupId == door.taskId }.map { MembershipAclKeys.symlink(it.id) }
                val key = inside.randomOrNull() ?: return "nothing" to emptyMap()
                repo.setMembershipChildChoice(door.id, key, AclChoice.values()[kind % 3]); "hide"
            }
        }
        now += 1_000
        places().broken().forEach { (rule, text) -> if (rule !in before.broken()) broken.getOrPut(rule) { text } }
        return said to broken
    }

    private fun Places.reachesAwake(id: String): Boolean {
        var at = byId[id]
        while (at != null) { if (at.isAsleep || at.isCompleted) return false; at = at.parentId?.let { byId[it] ?: return false } }
        return true
    }

    private fun <T> List<T>.randomOrNull(): T? = if (isEmpty()) null else this[random.nextInt(size)]
}
