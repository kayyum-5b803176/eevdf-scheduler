package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskscheduling.RealtimePlug
import com.eevdf.capabilities.taskscheduling.RealtimeState
import com.eevdf.capabilities.taskscheduling.DeadlinePlug
import com.eevdf.capabilities.taskscheduling.SchedulerStart
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import com.eevdf.capabilities.taskstorage.scheduling.EEVDFScheduler
import com.eevdf.capabilities.taskstorage.scheduling.HoistRanker
import com.eevdf.capabilities.taskstorage.scheduling.HoistRanker.Companion.TIER_DL
import com.eevdf.capabilities.taskstorage.scheduling.HoistRanker.Companion.TIER_FAIR
import com.eevdf.capabilities.taskstorage.scheduling.HoistRanker.Companion.TIER_RT
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The rank of a group is the best DL/RT state in it or beneath it, as far as the hoist level reaches; without a
 * limit the hoist climbs through every ancestor. Level-by-level ordering is `sortedBy { rank }`, which is what these tests assert.
 */
class HoistRankerTest {

    private val now = 1_000_000_000_000L

    private fun fair(id: String, parent: String? = null, vdl: Double = 0.0, group: Boolean = false) =
        Task(id = id, name = id, priority = 5, timeSliceSeconds = 60, parentId = parent, isGroup = group,
            virtualDeadline = vdl)

    /** DL-active (never-started budget, so "active"); [remaining] = seconds left in the period. */
    private fun dl(id: String, parent: String?, remaining: Long, vdl: Double = 0.0, active: Boolean = true) =
        Task(id = id, name = id, priority = 5, timeSliceSeconds = 60, parentId = parent, virtualDeadline = vdl,
            schedulerClass = "dl_sched_class", dlRuntimeSeconds = 100, dlDeadlineSeconds = 1000,
            dlPeriodStartEpoch = now - (1000 - remaining) * 1000,
            dlRuntimeUsedSeconds = if (active) 0 else 100)

    /** RT task whose window is open every day, all day. */
    private fun rt(id: String, parent: String?, prio: Int = 50) =
        Task(id = id, name = id, priority = 5, timeSliceSeconds = 60, parentId = parent,
            schedulerClass = "rt_sched_class", rtPriority = prio, rtActiveDays = 0x7F,
            rtActivationHour = 0, rtActivationMinute = 0, rtActivationSecond = 0, rtSliceTimeoutSeconds = 604_800)

    private fun ranker(tasks: List<Task>, memberships: List<TaskMembership> = emptyList(), reachAt: (Int) -> Int = { Int.MAX_VALUE }) = HoistRanker(
        EEVDFScheduler.withMemberships(tasks, memberships), memberships, DoorAcl(memberships, emptyList()), reachAt, { deadline.ask(it.deadlineQuestion(now)) }, { realtime.ask(it.realtimeQuestion(now)).state == RealtimeState.OPEN })

    private val boxes = CoreRouter(Supervisor(), BusLog()).let { SchedulerStart(it); it.port(Node("task-storage", "test.kt")) }
    private val deadline = boxes.connect(DeadlinePlug.READ)
    private val realtime = boxes.connect(RealtimePlug.READ)

    private fun order(r: HoistRanker, level: List<Task>) = level.sortedBy { r.rank(it, null, 0) }.map { it.id }

    @Test fun `a deep DL task hoists every ancestor at its own level`() {
        // root: fitness(vdl 1), chores(vdl 2), work(vdl 3) > notes(vdl 1), projects(vdl 2) > draft(vdl 1), report(DL)
        val tasks = listOf(
            fair("fitness", vdl = 1.0), fair("chores", vdl = 2.0, group = true),
            fair("work", vdl = 3.0, group = true),
            fair("notes", "work", 1.0), fair("projects", "work", 2.0, group = true),
            fair("draft", "projects", 1.0), dl("report", "projects", remaining = 500),
        )
        val r = ranker(tasks)
        val byId = tasks.associateBy { it.id }
        fun kids(p: String?) = tasks.filter { it.parentId == p }

        assertEquals(listOf("work", "fitness", "chores"), order(r, kids(null)))
        assertEquals(listOf("projects", "notes"), order(r, kids("work")))
        assertEquals(listOf("report", "draft"), order(r, kids("projects")))
        assertEquals(TIER_DL, r.rank(byId.getValue("work"), null, 0).tier)
    }

    @Test fun `a fair group with nothing urgent inside keeps its own virtual deadline`() {
        val g = fair("g", vdl = 9.0, group = true)
        val r = ranker(listOf(g, fair("a", "g")))
        assertEquals(TIER_FAIR, r.rank(g, null, 0).tier)
        assertEquals(9.0, r.rank(g, null, 0).urgency, 0.0)
    }

    @Test fun `DL beats RT beats fair across hoisted groups`() {
        val tasks = listOf(
            fair("fairG", vdl = 0.0, group = true), fair("f1", "fairG"),
            fair("rtG", vdl = 5.0, group = true), rt("r1", "rtG"),
            fair("dlG", vdl = 9.0, group = true), dl("d1", "dlG", remaining = 700),
        )
        val r = ranker(tasks)
        assertEquals(listOf("dlG", "rtG", "fairG"), order(r, tasks.filter { it.parentId == null }))
    }

    @Test fun `two hoisted groups are ordered by their most urgent descendant (EDF)`() {
        val tasks = listOf(
            fair("a", vdl = 1.0, group = true), dl("a1", "a", remaining = 900),
            fair("b", vdl = 2.0, group = true), dl("b1", "b", remaining = 100),
        )
        assertEquals(listOf("b", "a"), order(ranker(tasks), tasks.filter { it.parentId == null }))
    }

    @Test fun `RT groups order by highest active priority`() {
        val tasks = listOf(
            fair("a", group = true), rt("a1", "a", prio = 10),
            fair("b", group = true), rt("b1", "b", prio = 90),
        )
        assertEquals(listOf("b", "a"), order(ranker(tasks), tasks.filter { it.parentId == null }))
    }

    @Test fun `an exhausted DL descendant does not hoist`() {
        val g = fair("g", vdl = 5.0, group = true)
        val tasks = listOf(g, dl("d", "g", remaining = 100, active = false), fair("other", vdl = 1.0))
        val r = ranker(tasks)
        assertEquals(TIER_FAIR, r.rank(g, null, 0).tier)
        assertEquals(listOf("other", "g"), order(r, listOf(g, tasks.last())))
    }

    @Test fun `a group with its own DL class and a more urgent descendant takes the descendant's urgency`() {
        val g = dl("g", null, remaining = 800).copy(isGroup = true)
        val r = ranker(listOf(g, dl("kid", "g", remaining = 50)))
        assertEquals(50.0, r.rank(g, null, 0).urgency, 0.0)
    }

    @Test fun `a hardlink placement hoists through its own path only`() {
        // real group "shared" holds an active DL task; it is also hardlinked under "host". The placement under
        // host is a synthetic entry whose children are shared's children, so host hoists via the placement.
        val tasks = listOf(
            fair("host", vdl = 3.0, group = true), fair("plain", vdl = 1.0),
            fair("shared", vdl = 8.0, group = true), dl("d", "shared", remaining = 300),
        )
        val m = TaskMembership(id = "m1", taskId = "shared", groupId = "host")
        val r = ranker(tasks, listOf(m))
        val host = tasks.first { it.id == "host" }
        assertEquals(TIER_DL, r.rank(host, null, 0).tier)
        assertEquals(TIER_FAIR, r.rank(tasks.first { it.id == "plain" }, null, 0).tier)
    }

    @Test fun `RT tier is reported for a group holding only an RT task`() {
        val g = fair("g", group = true)
        assertEquals(TIER_RT, ranker(listOf(g, rt("r", "g"))).rank(g, null, 0).tier)
    }

    @Test fun `a parent cycle in the data terminates`() {
        val a = fair("a", parent = "b", group = true); val b = fair("b", parent = "a", group = true)
        assertEquals(TIER_FAIR, ranker(listOf(a, b)).rank(a, null, 0).tier)
    }

    // The example of 7.87.0: Work > Call (DL), Project > Report > Send file (DL); a plain row with an earlier deadline in each list.
    private val example = listOf(
        fair("work", vdl = 9.0, group = true), fair("home", vdl = 1.0),
        fair("project", "work", 9.0, group = true), fair("mail", "work", 1.0), dl("call", "work", remaining = 900),
        fair("report", "project", 9.0, group = true), fair("notes", "project", 1.0),
        dl("send", "report", remaining = 500, vdl = 9.0), fair("draft", "report", 1.0),
    )

    /** Which of the four rows stand above the plain row of their list. */
    private fun hoisted(reachAt: (Int) -> Int): String {
        val r = ranker(example, reachAt = reachAt)
        val rows = listOf("work" to "home", "project" to "mail", "report" to "notes", "send" to "draft")
        return rows.mapIndexed { depth, (row, plain) ->
            fun rank(id: String) = r.rank(example.first { it.id == id }, null, depth)
            if (rank(row) < rank(plain)) "y" else "-"
        }.joinToString("")
    }

    @Test fun `down cuts the hoist off in the first lists`() {
        val down = { level: Int -> { depth: Int -> if (depth < level) 0 else Int.MAX_VALUE } }
        assertEquals(listOf("yyyy", "-yyy", "--yy", "---y", "---y"), listOf(0, 1, 2, 3, 7).map { hoisted(down(it)) })
    }

    @Test fun `up hoists only the nearest groups`() {
        val up = { level: Int -> { _: Int -> level } }
        assertEquals(listOf("---y", "y-yy", "yyyy", "yyyy", "yyyy"), listOf(0, 1, 2, 3, 7).map { hoisted(up(it)) })
    }

    @Test fun `the depth of an opened group's list counts from the real top, through a hardlink from where it is placed`() {
        val m = TaskMembership(id = "m1", taskId = "report", groupId = "work")
        val r = ranker(example, listOf(m))
        assertEquals(listOf(0, 1, 2, 3), listOf(null, "work", "project", "report").map { r.listDepth(it, null) })
        assertEquals(2, r.listDepth("report", "m1"))
    }

    // ── The order of a list (7.96.0) ──

    private fun ran(id: String, vrt: Double, slice: Long, quotaLeft: Boolean = true) = Task(id = id, name = id, priority = 4, timeSliceSeconds = slice,
        vruntime = vrt, quotaSeconds = 600, quotaPeriodSeconds = 3600, quotaPeriodStartEpoch = now, quotaUsedSeconds = if (quotaLeft) 0 else 900)

    @Test fun `who is not ahead of the average goes first`() {
        val level = listOf(ran("read", 675.0, 60), ran("email", 600.0, 300), ran("study", 525.0, 1800), ran("write", 300.0, 1200))
        assertEquals(listOf("write", "study", "email", "read"), ranker(level).order(level, null, 0, toTheEnd = { false }).map { it.id })
    }

    @Test fun `over its quota it goes to the end only when that is chosen, and never before a deadline`() {
        val level = listOf(ran("over", 100.0, 60, quotaLeft = false), ran("b", 200.0, 60), ran("c", 300.0, 60), dl("d", null, remaining = 500))
        assertEquals(listOf("d", "over", "b", "c"), ranker(level).order(level, null, 0, toTheEnd = { false }).map { it.id })
        assertEquals(listOf("d", "b", "c", "over"), ranker(level).order(level, null, 0, toTheEnd = { it.quotaUsedSeconds > it.quotaSeconds }).map { it.id })
        val both = listOf(level[1], dl("d", null, remaining = 500).copy(quotaSeconds = 600, quotaPeriodSeconds = 3600, quotaPeriodStartEpoch = now, quotaUsedSeconds = 900))
        assertEquals(listOf("d", "b"), ranker(both).order(both, null, 0, toTheEnd = { it.quotaUsedSeconds > it.quotaSeconds }).map { it.id })
    }

    @Test fun `a hardlink stands where its own run time puts it`() {
        val group = fair("g", group = true)
        val shared = ran("shared", 10.0, 60); val x = ran("x", 100.0, 60).copy(parentId = "g"); val y = ran("y", 300.0, 60).copy(parentId = "g")
        val link = TaskMembership(id = "m", taskId = "shared", groupId = "g", vruntime = 200.0)
        val r = ranker(listOf(group, shared, x, y), listOf(link))
        val level = EEVDFScheduler.withMemberships(listOf(group, shared, x, y), listOf(link)).filter { it.parentId == "g" }
        assertEquals(listOf("x", "shared", "y"), r.order(level, null, 1, toTheEnd = { false }).map { it.name })
    }
}
