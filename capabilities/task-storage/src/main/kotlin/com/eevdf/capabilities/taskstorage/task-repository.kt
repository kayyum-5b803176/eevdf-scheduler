package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks
import com.eevdf.capabilities.tasklinks.Refusal
import com.eevdf.capabilities.taskscheduling.Effort
import com.eevdf.capabilities.taskscheduling.SlotChange
import com.eevdf.capabilities.taskscheduling.SlotPlace
import com.eevdf.capabilities.taskstorage.TaskLoadFactor

import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ClassWake
import com.eevdf.kernel.eventbus.ClassWakeCause
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TaskRepository @Inject constructor(
    private val dao: TaskDao,
    private val interruptReturnDao: InterruptReturnDao,
    private val loadFactorDao: TaskLoadFactorDao,
    private val taskLinkDao: TaskLinkDao,               // ← new: symlinks
    private val taskMembershipDao: TaskMembershipDao,   // ← new: hardlinks
    private val membershipAclDao: MembershipAclDao,     // ← new: hardlink ACL (hidden direct children)
    /** Kernel event bus (v1), for the topics not moved to bus v2 yet. */
    private val bus: EventBus,
    /** Tells the app that tasks were saved (rule 3: bus-only, never a direct call out). */
    private val news: TaskNews,
    /** Single source of "now" for every scheduling decision (kernel rule 1) —
     *  never `System.currentTimeMillis()` inline. See kernel/clock/Clock's KDoc. */
    private val clock: Clock,
    net: CoreRouter,
) {
    private val port = net.port(Node("task-storage", "task-repository.kt"))
    private val sleep = SleepAsker(port)
    private val slots = SlotAsker(port)
    private val fair = FairAsker(port)
    private val placed = PlacedTasks(port)
    private val placeStore = PlaceStore(taskMembershipDao, taskLinkDao)
    private val order = OrderKeeper(dao, placeStore, placed, sleep, fair)
    private val place = PlaceAsker(port, dao, placeStore)

    val allTasks: LiveData<List<Task>> = dao.getAllTasks()

    /**
     * EVERY non-completed task, sleeping ones AND tasks waiting for a semaphore
     * slot included. Only the Sleep / Wait tabs and the wake pass read this;
     * everything else uses [activeTasks].
     */
    val activeTasksIncludingSleeping: LiveData<List<Task>> = dao.getActiveTasks()

    /** Every link of every type. For who asks where tasks are shown; who draws one type has the list of that type below. */
    val links: LiveData<List<LinkRow>> = placeStore.live()

    /**
     * The tasks every list, scheduler and share computation sees: non-completed
     * and shown at one place at least ([SleepAsker]): not asleep, not waiting for a slot, and not only in hidden groups. When a box does not
     * answer, all are shown. The home of a task in this list can still be hidden: then its `parentId` is not in the list.
     * A hidden task behaves as if it did not exist; because
     * this is derived from the same Room LiveData, it updates the moment a task
     * is put to sleep or woken.
     */
    val activeTasks: LiveData<List<Task>> = MediatorLiveData<List<Task>>().apply {
        fun rebuild() { value = (activeTasksIncludingSleeping.value ?: return).let { all -> sleep.awake(all, links.value ?: return) ?: all } }
        addSource(activeTasksIncludingSleeping) { rebuild() }
        addSource(links)                        { rebuild() }
    }
    val completedTasks: LiveData<List<Task>> = dao.getCompletedTasks()
    val activeGroups: LiveData<List<Task>> = dao.getActiveGroups()

    // ── Links (symlinks) + Memberships (hardlinks) ────────────────────────────

    /** Symlinks whose target is asleep are hidden too — they must not render as "broken". */
    val allTaskLinks: LiveData<List<TaskLink>> = MediatorLiveData<List<TaskLink>>().apply {
        var links: List<TaskLink>? = null
        var tasks: Set<String>?    = null
        fun rebuild() {
            val l = links ?: return
            val t = tasks ?: return
            val asleep = activeTasksIncludingSleeping.value.orEmpty().mapTo(HashSet()) { it.id } - t
            value = if (asleep.isEmpty()) l else l.filter { it.targetTaskId !in asleep }
        }
        addSource(taskLinkDao.getAll())          { links = it; rebuild() }
        addSource(activeTasks)                   { list -> tasks = list.mapTo(HashSet()) { it.id }; rebuild() }
    }

    /** Every hardlink. One of a hidden task, or in a hidden group, shows nothing: the task or the group is not in [activeTasks] (7.98.22). */
    val allTaskMemberships: LiveData<List<TaskMembership>> = taskMembershipDao.getAll()

    /**
     * Every hardlink ACL rule (see [MembershipAcl]) — the same shape as
     * [allTaskMemberships], so a list builder subscribes to both the same way
     * and flipping one switch refreshes the lists immediately. Unfiltered: a
     * row for an asleep task's placement is simply never consulted.
     */
    val allMembershipAcl: LiveData<List<MembershipAcl>> = membershipAclDao.getAll()

    /** Which of [groups] the task may not go to, and why. [moves]: its home goes there; otherwise it gets a hardlink there. */
    suspend fun refusedGroups(taskId: String, groups: Collection<String>, moves: Boolean): Map<String, Refusal> =
        withContext(Dispatchers.IO) { place.refused(taskId, groups, moves) }

    /** Creates a symlink: [hostGroupId] shows [targetTaskId] as a live pointer. */
    suspend fun createSymlink(targetTaskId: String, hostGroupId: String) = withContext(Dispatchers.IO) {
        taskLinkDao.insert(TaskLink(targetTaskId = targetTaskId, hostGroupId = hostGroupId))
    }

    suspend fun deleteSymlink(linkId: String) = withContext(Dispatchers.IO) {
        taskLinkDao.deleteById(linkId)
        // The pointer was a hosted child of its group: drop any row hiding it.
        membershipAclDao.deleteByChildKey(MembershipAclKeys.symlink(linkId))
    }

    /**
     * Creates a hardlink: an extra real placement of [taskId] inside [hostGroupId],
     * started by the same rule as a new task ([FairAsker.startOf], since 7.98.9): at the
     * average of that list by weight, so it doesn't unfairly jump the queue on
     * arrival. The list is what is shown there: real children AND the other
     * hardlink placements, without what sleeps, waits for a slot or is done.
     *
     * [newChildrenHidden] is the placement's default visibility for the
     * children of [taskId] when it is a group (see [TaskMembership.newChildrenHidden]).
     * Existing children have no ACL row yet, so `true` hides all of them
     * through this new placement too; un-hide the ones wanted afterwards.
     *
     * @return why it was not made, or null when it was.
     */
    suspend fun createHardlink(
        taskId: String, hostGroupId: String, newChildrenHidden: Boolean = false,
    ): Refusal? = withContext(Dispatchers.IO) {
        place.refused(taskId, listOf(hostGroupId), moves = false)[hostGroupId]?.let { return@withContext it }
        val membership = TaskMembership(taskId = taskId, groupId = hostGroupId, newChildrenHidden = newChildrenHidden)
        val active    = dao.getActiveTasksSync()
        val listed    = listed(active, hiddenOf(active), hostGroupId)
        val placement = Task(id = membership.id, name = "", parentId = hostGroupId, priority = 1, timeSliceSeconds = 0L)
        val start     = startAmong(placement, listed)
        taskMembershipDao.insert(membership.copy(vruntime = start))
        port.moveVrt(membership.id, start, MoveReason.BEGIN)
        null
    }

    suspend fun deleteHardlink(membershipId: String) = withContext(Dispatchers.IO) {
        taskMembershipDao.deleteById(membershipId)
        removeMembershipAcl(membershipId)
    }

    /** Drops the placement's own ACL, and the row (under its host group's doors) that named it as a hosted child. */
    private suspend fun removeMembershipAcl(membershipId: String) {
        membershipAclDao.deleteByMembership(membershipId)
        membershipAclDao.deleteByChildKey(MembershipAclKeys.membership(membershipId))
    }

    // ── Hardlink ACL ──────────────────────────────────────────────────────────
    // Hide chosen items — at ANY depth — inside a hardlinked group when viewed
    // through ONE placement. Nothing here touches the hidden item or its real
    // placement. A rule row = Hide / Show; no row = Inherit (see MembershipAcl).

    suspend fun getMembership(membershipId: String): TaskMembership? =
        withContext(Dispatchers.IO) { taskMembershipDao.getById(membershipId) }

    /** The rules of one placement. An item with no rule inherits from its parent chain. */
    suspend fun getMembershipAcl(membershipId: String): List<MembershipAcl> =
        withContext(Dispatchers.IO) { membershipAclDao.getForMembership(membershipId) }

    /**
     * Stores what the user picked for the item [childKey] (see [MembershipAclKeys])
     * under this placement: [AclChoice.INHERIT] removes its rule, HIDE / SHOW
     * write one. Takes effect at any depth below the placement's group.
     */
    suspend fun setMembershipChildChoice(membershipId: String, childKey: String, choice: AclChoice) =
        withContext(Dispatchers.IO) {
            when (choice) {
                AclChoice.INHERIT -> membershipAclDao.deleteRule(membershipId, childKey)
                AclChoice.HIDE    -> membershipAclDao.upsert(MembershipAcl(membershipId, childKey, hidden = true))
                AclChoice.SHOW    -> membershipAclDao.upsert(MembershipAcl(membershipId, childKey, hidden = false))
            }
        }

    /**
     * Sets the placement's default for the group's DIRECT children that have
     * no rule of their own. Deeper items follow their parent, not this flag.
     */
    suspend fun setMembershipNewChildrenHidden(membershipId: String, hidden: Boolean) =
        withContext(Dispatchers.IO) { taskMembershipDao.updateNewChildrenHidden(membershipId, hidden) }

    suspend fun getMembershipsForGroup(groupId: String): List<TaskMembership> =
        withContext(Dispatchers.IO) { taskMembershipDao.getForGroup(groupId) }

    suspend fun getLinksForHost(groupId: String): List<TaskLink> =
        withContext(Dispatchers.IO) { taskLinkDao.getForHost(groupId) }

    // ── Identity (kind:id) ────────────────────────────────────────────────────
    //
    // Every number is handed out here, under ONE lock, so two saves at the same
    // moment can never take the same ID. There is deliberately no unique index:
    // multi-device sync writes with INSERT OR REPLACE, and an index would let a
    // remote row silently delete a different local task. See IdentityRules.

    private val identityLock = Mutex()

    /**
     * The ID the next task of [kind] would get: the smallest free number in that
     * kind's pool. [excludeTaskId] is the task being edited (its own number does
     * not count as taken). Null = the pool is full. A preview — nothing is reserved
     * until the task is saved.
     */
    suspend fun nextIdentityId(kind: IdentityKind, excludeTaskId: String?): Int? =
        withContext(Dispatchers.IO) {
            IdentityRules.nextId(kind, dao.getIdentitiesExcept(excludeTaskId ?: ""))
        }

    /**
     * Moves [taskId] into [kind]'s pool with a fresh smallest-free ID. A no-op when
     * the task is already that kind, so saving an edit that did not touch the kind
     * keeps the number it has. Column-targeted: never rewrites the rest of the row.
     */
    suspend fun changeIdentityKind(taskId: String, kind: IdentityKind) {
        withContext(Dispatchers.IO) {
            identityLock.withLock {
                val prev = dao.getTaskById(taskId) ?: return@withLock
                if (IdentityRules.parse(prev.identity)?.kind == kind) return@withLock
                val id = IdentityRules.nextId(kind, dao.getIdentitiesExcept(taskId))
                    ?: throw IdentityPoolFullException(kind)
                dao.setIdentity(taskId, IdentityRules.format(kind, id))
                android.util.Log.i("EEVDF-Identity", "kind changed $taskId: ${prev.identity} -> ${IdentityRules.format(kind, id)}")
            }
        }
        news.saved(taskId)
    }

    /**
     * Gives every task whose identity is missing, malformed, reserved or a
     * duplicate a valid one (the older task keeps a contested number). Needed
     * after sync, which does not carry identities between devices: a task that
     * arrives from another phone has none here yet.
     */
    suspend fun repairIdentities() = withContext(Dispatchers.IO) {
        identityLock.withLock {
            IdentityRules.repair(dao.getIdentityRows()).forEach { (taskId, identity) ->
                dao.setIdentity(taskId, identity)
            }
        }
    }

    /** The identity [task] should be stored with, given every OTHER task's identity. */
    private suspend fun resolveIdentity(task: Task): String =
        IdentityRules.resolve(task.identity, dao.getIdentitiesExcept(task.id))
            ?: throw IdentityPoolFullException(
                IdentityRules.parseKind(task.identity) ?: IdentityKind.DEFAULT)

    // ── Load factor side table ────────────────────────────────────────────────

    /** Returns the [TaskLoadFactor] entry for [taskId], or null if not yet configured. */
    suspend fun getLoadFactor(taskId: String): TaskLoadFactor? = withContext(Dispatchers.IO) {
        loadFactorDao.get(taskId)
    }

    /** What the load of [task] climbs towards while it runs. */
    suspend fun effortOf(task: Task): Effort = TaskLoadFactor.effort(getLoadFactor(task.id), task.loadFactor)

    /**
     * Persists a [TaskLoadFactor] entry (insert or replace).
     * Called from [SaveHandler] after the [Task] row is written.
     */
    suspend fun saveLoadFactor(entry: TaskLoadFactor) = withContext(Dispatchers.IO) {
        loadFactorDao.upsert(entry)
    }

    suspend fun insert(task: Task) = withContext(Dispatchers.IO) {
        // The identity is chosen and the row written under one lock (see above), so a
        // number can never be handed out twice. Stamped in place like the semaphore
        // fields, so the caller's own object carries the result.
        identityLock.withLock {
            task.identity = resolveIdentity(task)
            insertResolved(task)
        }
    }

    /** Where [task], new in its list, starts. The fair box does not answer: as the last of its list, so that it takes nothing from the [others]. */
    private fun startAmong(task: Task, others: List<Task>): Double =
        fair.startOf(task, others) ?: others.filter { it.parentId == task.parentId }.maxOfOrNull { it.vruntime } ?: 0.0

    /** [pool] with the hardlinks that are placed in [groupId]; the top list has none. */
    private suspend fun withHardlinks(pool: List<Task>, groupId: String?): List<Task> =
        if (groupId == null) pool else placed.of(pool, placeStore.links().filter { it.group == groupId })

    /**
     * What the list [groupId] shows: its tasks that are not [hidden] or done, and its hardlinks. The same for who comes in, goes to sleep, wakes up or
     * gets a slot. In a hidden group, or when it is not known who is hidden: those that do not sleep themselves.
     */
    private suspend fun listed(all: List<Task>, hidden: Set<String>?, groupId: String?): List<Task> {
        val shown = all.filter { !it.isCompleted && if (hidden == null || groupId in hidden) !it.isAsleep else it.id !in hidden }
        return withHardlinks(shown, groupId).filter { it.parentId == groupId }
    }

    /** [task] came into another group and starts there like a new one (7.98.14). A sleeping one is placed when it wakes. */
    private suspend fun placeMoved(task: Task, event: Long) {
        if (task.isAsleep || task.isCompleted) return
        val active = dao.getActiveTasksSync()
        val others = listed(active, hiddenOf(active), task.parentId).filter { it.id != task.id }
        port.moveVrt(task.id, startAmong(task, others), MoveReason.MOVE, event)
        order.settle()
    }

    private suspend fun insertResolved(task: Task) {
        val rawActive = dao.getActiveTasksSync()
        // A task created in a semaphore group ARRIVES: back of the queue, and it
        // takes a slot only if one is free and nobody waits ahead of it. Stamped
        // in place so the caller's object carries the result.
        val slot      = takeSlot(task, rawActive, clock.nowEpochMillis())
        val pool      = sleep.awake(rawActive, placeStore.links())
        // The sleep box does not answer: the new task is saved all the same, placed among those that do not sleep themselves.
        val existing  = (pool ?: rawActive.filter { !it.isAsleep }).toMutableList()
        // A task added INTO a sleeping group is hidden with it, so it is placed
        // among that group's own (non-sleeping) children and kept out of the
        // awake pool — it must not distort anyone's average while it is hidden.
        val parentAsleep = task.parentId != null &&
            rawActive.any { it.id == task.parentId } && existing.none { it.id == task.parentId }

        // ── Bug fix: Linux EEVDF place_entity for new tasks ──────────────────
        // Before this fix, every new task started with vruntime = 0.  The scheduler
        // saw a huge positive lag (avgVr − 0) × weight and kept picking the new task
        // first, starving all existing tasks until vruntime "caught up".
        //
        // Fix: mirrors Linux's place_entity(ENQUEUE_INITIAL) which clamps lag to 0
        // for a never-run task → vruntime = avg_vruntime → lag = 0 → eligible
        // immediately but with no scheduling advantage over existing tasks.
        val others = if (parentAsleep) rawActive.filter { !it.isAsleep } else existing
        task.vruntime = startAmong(task, withHardlinks(others, task.parentId))

        // A task that has to wait is hidden: it must not distort anyone's average.
        val waitsForSlot = slot?.waits == true && !task.isCompleted && !task.isAsleep
        if (!parentAsleep && !waitsForSlot) existing.add(task)
        val vrt = task.vruntime
        dao.insert(task)
        port.moveVrt(task.id, vrt, MoveReason.BEGIN)
        if (pool != null) order.settle(existing)
        // Lets any capability react to a new task: task-list-screen refreshes its EEVDF stats even when the write came
        // from a capability that never touches TaskViewModel (group-picker, links-screen, backup-restore).
        news.saved(task.id)
    }

    /** Saves [wanted]. A group it may not be in ([refusedGroups]) is not taken over: everything else is saved and it stays where it was. */
    suspend fun update(wanted: Task) = save(wanted, clock.nowEpochMillis())

    /** [moveEvent]: tells this move of the VRT from others, see [MoveReason.id]. */
    private suspend fun save(wanted: Task, moveEvent: Long) = withContext(Dispatchers.IO) {
        val prev = dao.getTaskById(wanted.id)
        val refusal = wanted.parentId?.takeIf { prev != null && prev.parentId != it }?.let { place.refused(wanted.id, listOf(it), moves = true)[it] }
        if (refusal != null) android.util.Log.w("TaskRepository", "${wanted.id} stays in its group: $refusal")
        val task = if (refusal == null) wanted else wanted.copy(parentId = prev?.parentId)
        val toWrite: Task = if (prev == null) task else {
            // Moving into another group, or un-doing a completed task, is an ARRIVAL:
            // back of that group's queue. Otherwise the slot is owned by the
            // semaphore rules, never by a caller's (possibly stale) copy.
            val rejoined = prev.parentId != task.parentId || (prev.isCompleted && !task.isCompleted)
            val next = if (rejoined) {
                task.copy().also { takeSlot(it, dao.getActiveTasksSync(), clock.nowEpochMillis()) }
            } else {
                task.copy(semaphoreHeld = prev.semaphoreHeld, semaphoreQueuedAt = prev.semaphoreQueuedAt)
            }
            // Switching the semaphore ON: the oldest N existing children become the
            // holders BEFORE the group row flips, so nothing flickers out of view.
            if (next.semaphoreEnabled && !prev.semaphoreEnabled) admitExistingChildren(next)
            next
        }
        // The identity is owned by changeIdentityKind, never by a caller's (possibly
        // stale) copy — TaskDao.update keeps the stored one, for this and every other full-row write.
        dao.update(toWrite)
        if (prev != null && prev.parentId != toWrite.parentId) placeMoved(toWrite, moveEvent)
        propagateInheritedLoadFactor(task.id, task.loadFactor)
        propagateInheritedTimeSlice(task.id, task.timeSliceSeconds, hashSetOf(task.id))
        if (prev != null) {
            // Switched OFF: every child is visible again and forgets its slot (N stays).
            if (prev.semaphoreEnabled && !toWrite.semaphoreEnabled) dao.resetSemaphoreChildren(toWrite.id)
            // Something that changes who holds a slot: hand freed slots to the queue.
            if (prev.parentId != toWrite.parentId || prev.isCompleted != toWrite.isCompleted ||
                prev.semaphoreEnabled != toWrite.semaphoreEnabled || prev.semaphoreLimit != toWrite.semaphoreLimit) {
                reconcileSemaphores(setOfNotNull(prev.parentId, toWrite.parentId, toWrite.id))
            }
        }
        news.saved(task.id)
    }

    /**
     * Groups that are inside each other are shown nowhere: one of each such loop goes back to the top list, with all that is in it (7.98.14).
     * They come from a sync (two phones, each moved one into the other) or from before 7.98.13. Every device takes the same one and, with
     * the same event, makes the same move of its VRT.
     */
    suspend fun openLoops(): Int = withContext(Dispatchers.IO) {
        val out = place.loops().mapNotNull { dao.getTaskById(it) }
        for (task in out) {
            android.util.Log.w("TaskRepository", "${task.id} was inside itself; it goes to the top list")
            save(task.copy(parentId = null), moveEvent = 0L)
        }
        out.size
    }

    /**
     * Walks the task tree rooted at [parentId] and updates every descendant that
     * has [Task.timeSliceInherited] == true with the new [timeSliceSeconds] value.
     *
     * [remainingSeconds] is only synced when the child's timer is fully intact
     * (remainingSeconds == timeSliceSeconds) — a partially-consumed timer is left
     * alone so an in-progress session is not disrupted.
     *
     * [seen]: the tasks done so far, so that it ends when groups are inside each other (older data, or a sync).
     */
    private suspend fun propagateInheritedTimeSlice(parentId: String, timeSliceSeconds: Long, seen: MutableSet<String>) {
        val children = dao.getChildrenOf(parentId)
        for (child in children) {
            if (child.timeSliceInherited && seen.add(child.id)) {
                val syncedRemaining =
                    if (child.remainingSeconds == child.timeSliceSeconds) timeSliceSeconds
                    else child.remainingSeconds
                dao.update(child.copy(
                    timeSliceSeconds = timeSliceSeconds,
                    remainingSeconds = syncedRemaining
                ))
                propagateInheritedTimeSlice(child.id, timeSliceSeconds, seen)
            }
        }
    }

    /**
     * Walks up the ancestor chain from [taskId] to find the nearest
     * [TaskLoadFactor] entry whose [TaskLoadFactor.enabled] == true (i.e. the task
     * whose sliders were manually configured by the user).
     *
     * Returns null when no such ancestor exists — callers fall back to (4, 4, 4).
     *
     * This is the single source of truth for "which slider values should an
     * auto-inherited task display / store?"  Both the propagation path (repository)
     * and the UI population path (LoadFactorSection) use this logic so they
     * always agree, regardless of how deeply auto tasks are nested.
     */
    private suspend fun findNearestEnabledLoadFactor(taskId: String): TaskLoadFactor? {
        var currentId: String? = taskId
        val seen = HashSet<String>()   // groups inside each other: stop after one round
        while (currentId != null && seen.add(currentId)) {
            val entry = loadFactorDao.get(currentId)
            if (entry != null && entry.enabled) return entry
            // This node is also auto (or has no entry) — walk up to its parent
            val task = dao.getTaskById(currentId) ?: break
            currentId = task.parentId
        }
        return null   // no manually-configured ancestor in the chain
    }

    /**
     * Walks the task tree rooted at [parentId] updating every inheriting descendant.
     *
     * ── Slider value resolution ──────────────────────────────────────────────
     * Rather than copying the direct parent's stored slider values (which may
     * themselves be auto-inherited and therefore stale), we resolve the canonical
     * values ONCE by walking up to the nearest ancestor with enabled == true via
     * [findNearestEnabledLoadFactor].  Those values are then passed unchanged to
     * every level of the subtree via [propagateWithValues].
     *
     * This means:
     *   • A → B (auto) → C (auto)  with A enabled(2,4,6):  B and C both get (2,4,6) ✓
     *   • A (auto) → B (auto) with no enabled ancestor:    B gets (4,4,4)           ✓
     *
     * Stops recursing into a branch only when a child has manually overridden its
     * own load factor (loadFactorInherited == false), preserving that child's
     * explicit choice while still propagating to its siblings.
     */
    private suspend fun propagateInheritedLoadFactor(parentId: String, loadFactor: Double) {
        // Resolve the canonical slider values from the nearest manually-configured ancestor.
        val effectiveEntry = findNearestEnabledLoadFactor(parentId)
        val effCognitive   = effectiveEntry?.cognitive ?: TaskLoadFactor.DEFAULT_COGNITIVE
        val effPhysical    = effectiveEntry?.physical  ?: TaskLoadFactor.DEFAULT_PHYSICAL
        val effEmotional   = effectiveEntry?.emotional ?: TaskLoadFactor.DEFAULT_EMOTIONAL
        propagateWithValues(parentId, loadFactor, effCognitive, effPhysical, effEmotional, hashSetOf(parentId))
    }

    /**
     * Inner recursive worker for [propagateInheritedLoadFactor].
     *
     * Accepts the already-resolved slider values so they are computed only once
     * at the top of the call, then passed unchanged through every level of the
     * subtree — no redundant DB reads per level.
     */
    private suspend fun propagateWithValues(
        parentId:  String,
        loadFactor: Double,
        cognitive:  Int,
        physical:   Int,
        emotional:  Int,
        seen:       MutableSet<String>,
    ) {
        val children = dao.getChildrenOf(parentId)
        for (child in children) {
            if (child.loadFactorInherited && seen.add(child.id)) {
                dao.update(child.copy(loadFactor = loadFactor))
                loadFactorDao.upsert(TaskLoadFactor(
                    taskId    = child.id,
                    cognitive = cognitive,
                    physical  = physical,
                    emotional = emotional,
                    enabled   = false,
                ))
                propagateWithValues(child.id, loadFactor, cognitive, physical, emotional, seen)
            }
        }
    }

    /** Batch-persists a list of tasks whose [Task.internalWeight] was re-synced. */
    suspend fun updateBatch(tasks: List<Task>) = withContext(Dispatchers.IO) {
        if (tasks.isNotEmpty()) dao.updateAll(tasks)
    }

    /**
     * Unconditional, final deletion — no promotion check. Used by
     * [deleteOrPromote]'s zero-membership branch, and directly by
     * [clearCompleted]: `isCompleted` lives on the one shared [Task] row, not
     * per-placement, so a completed task is completed EVERYWHERE it appears —
     * there is no "it's still alive at another placement" scenario to protect
     * against the way there is for an explicit single-location [delete]. A
     * completed task's other membership placements are just leftover rows to
     * clean up together with it, never a reason to keep it alive.
     */
    private suspend fun forceDelete(task: Task, going: MutableSet<String> = HashSet()) {
        going += task.id
        if (task.isGroup) deleteDescendants(task.id, going)
        dao.delete(task)
        interruptReturnDao.clearByTask(task.id)
        loadFactorDao.clearByTask(task.id)
        // ACL rows first: their cleanup subqueries read task_memberships, which is
        // about to lose the very rows that name them.
        membershipAclDao.deleteByMembershipsOfTask(task.id)           // ACLs of this task's own placements
        membershipAclDao.deleteChildKeysOfMembershipsOfTask(task.id)  // those placements as hosted children elsewhere
        membershipAclDao.deleteByChildKey(MembershipAclKeys.real(task.id)) // this task as a real child, under every door
        taskMembershipDao.deleteByTask(task.id)
        if (task.isGroup) {
            // Doors OF this group went with deleteByMembershipsOfTask above (every
            // row hiding its hosted symlinks/placements is keyed by those doors).
            // What's left is the ACLs of placements hosted INSIDE it.
            membershipAclDao.deleteByMembershipsHostedIn(task.id)
            taskLinkDao.deleteByHost(task.id)
            taskMembershipDao.deleteByGroup(task.id)
        }
        // Symlinks pointing at this task persist as broken links — see TaskLink doc comment.
    }

    /**
     * Deletes [task], UNLESS it has a surviving [TaskMembership] elsewhere —
     * in which case that placement is promoted to become the task's new
     * primary [Task.parentId] instead, and the task itself lives on. This
     * mirrors real hardlink semantics deliberately: a task's data persists as
     * long as ANY placement (primary or membership) of it still exists; only
     * removing the very last one actually deletes it.
     *
     * Only `parentId` and `vruntime` are copied from the promoted membership.
     * `totalRunTime`/`runCount` are SHARED (see [TaskMembership] doc comment)
     * and already correct on [task] as-is — copying anything from the
     * (now-retired) membership row onto them would silently zero out the
     * task's real, current, shared lifetime totals. `eligibleTime`/
     * `virtualDeadline`/`lag` need no copying either: they're pure functions
     * of `vruntime` (recomputed fresh wherever needed), not independent state
     * to keep in sync.
     *
     * Used for both the top-level [delete] call and every real descendant
     * encountered by [deleteDescendants] — a hardlinked task several levels
     * deep inside a deleted group is promoted exactly the same way a
     * top-level hardlinked task would be, never silently destroyed just
     * because ITS ancestor happened to be the one the user deleted from.
     *
     * NOT used by [clearCompleted] — see [forceDelete]'s doc comment for why
     * completion specifically bypasses promotion.
     */
    private suspend fun deleteOrPromote(task: Task, going: MutableSet<String> = HashSet()) {
        // A place in a group that is going too is no home to move to.
        val remaining = taskMembershipDao.getForTask(task.id).filter { it.groupId !in going }
        if (remaining.isNotEmpty()) {
            val promoted = remaining.minWith(compareBy({ it.createdAt }, { it.id }))   // the oldest; then by id, so that every device takes the same
            // The old real placement is gone: forget every rule keyed by this task,
            // under any door and at any depth (it has exactly one real parent).
            membershipAclDao.deleteByChildKey(MembershipAclKeys.real(task.id))
            // The promoted placement turns into the task's real child of
            // promoted.groupId — carry over what that group's doors said about
            // the placement, so a hidden child doesn't pop back into view.
            val carried = membershipAclDao.getForChildKey(MembershipAclKeys.membership(promoted.id))
            // The promoted placement is a new home for the task: an arrival there.
            val moved = task.copy(parentId = promoted.groupId)
            takeSlot(moved, dao.getActiveTasksSync(), clock.nowEpochMillis())
            dao.update(moved)
            port.moveVrt(task.id, promoted.vruntime, MoveReason.HOME, promoted.createdAt)
            taskMembershipDao.deleteById(promoted.id)
            removeMembershipAcl(promoted.id)
            if (carried.isNotEmpty()) {
                membershipAclDao.upsertAll(carried.map { it.copy(childKey = MembershipAclKeys.real(task.id)) })
            }
            return
        }
        forceDelete(task, going)
    }

    suspend fun delete(task: Task) = withContext(Dispatchers.IO) {
        val parentId = dao.getTaskById(task.id)?.parentId ?: task.parentId
        deleteOrPromote(task)
        // A holder that is deleted frees its slot for the next waiter.
        parentId?.let { reconcileSemaphores(setOf(it)) }
        Unit
    }

    /** [going]: what is being deleted, so that it ends when groups are inside each other. */
    private suspend fun deleteDescendants(parentId: String, going: MutableSet<String>) {
        val children = dao.getAllChildrenOf(parentId)
        children.forEach { child -> if (child.id !in going) deleteOrPromote(child, going) }
    }

    suspend fun markCompleted(task: Task) = withContext(Dispatchers.IO) {
        val updated = task.copy(isCompleted = true, isRunning = false, remainingSeconds = 0)
        dao.update(updated)
        // The INT-A / INT-B return-to memory is deliberately KEPT here. A completed task
        // is simply not returnable while hidden (InterruptDelegate re-checks visibility
        // on every INT-back tap and shows a toast); only deleting the task (forceDelete)
        // removes the memory.
        // A holder that is marked done frees its slot for the next waiter.
        updated.parentId?.let { reconcileSemaphores(setOf(it)) }
        news.saved(task.id)
    }

    suspend fun stopAll() = withContext(Dispatchers.IO) { dao.stopAllRunning() }

    /**
     * Deletes every completed task — routed through [forceDelete] per task
     * (never [deleteOrPromote] — see [forceDelete]'s doc comment for why
     * completion specifically must not promote) rather than a single bulk
     * DELETE. This also picks up the interruptReturn/loadFactor/membership/
     * link-host cleanup [forceDelete] already does for a single delete, which
     * the old bulk query never performed.
     */
    suspend fun clearCompleted() = withContext(Dispatchers.IO) {
        dao.getCompletedTasksSync().forEach { forceDelete(it) }
    }

    suspend fun getTaskById(id: String): Task? = withContext(Dispatchers.IO) { dao.getTaskById(id) }

    // ── Per-tab, per-slot interrupt return-to persistence ─────────────────────

    /** Stores the non-interrupt task to return to for a (tab, slot) cell. */
    suspend fun saveInterruptReturn(tab: String, slot: String, taskId: String) =
        withContext(Dispatchers.IO) {
            interruptReturnDao.upsert(
                InterruptReturnEntry(
                    cellKey = InterruptReturnEntry.keyOf(tab, slot),
                    tab     = tab,
                    slot    = slot,
                    taskId  = taskId,
                )
            )
        }

    /** Returns the stored return-to task id for a (tab, slot) cell, or null. */
    suspend fun getInterruptReturnTaskId(tab: String, slot: String): String? =
        withContext(Dispatchers.IO) {
            interruptReturnDao.get(InterruptReturnEntry.keyOf(tab, slot))?.taskId
        }

    /** Clears the stored return-to for a (tab, slot) cell. */
    suspend fun clearInterruptReturn(tab: String, slot: String) =
        withContext(Dispatchers.IO) {
            interruptReturnDao.clear(InterruptReturnEntry.keyOf(tab, slot))
        }

    /** Removes any stored return-to pointing at [taskId] (e.g. on delete/complete). */
    suspend fun clearInterruptReturnByTask(taskId: String) =
        withContext(Dispatchers.IO) {
            interruptReturnDao.clearByTask(taskId)
        }

    suspend fun getActiveTaskByName(name: String): Task? =
        withContext(Dispatchers.IO) { dao.getActiveTaskByName(name) }

    /** Non-completed, non-sleeping tasks — the scheduling pool. */
    suspend fun getActiveTasksSync(): List<Task> = withContext(Dispatchers.IO) { awakeActiveSync() }

    /**
     * Every task that is not completed — asleep, queued or hidden ones included. For a planner that has to
     * know WHEN sleepers wake; anything that decides what is runnable now wants [getActiveTasksSync].
     */
    suspend fun getNotCompletedTasksSync(): List<Task> = withContext(Dispatchers.IO) { dao.getActiveTasksSync() }

    /**
     * Returns the active interrupt task occupying [slot] ("A" or "B"), or null
     * if no task is currently assigned to that slot. Used by [CallSwitchService]
     * to resolve the call target from a slot label rather than a stored task ID,
     * so re-assigning the interrupt task in the UI needs no settings re-sync.
     */
    suspend fun getInterruptTaskBySlot(slot: String): Task? =
        withContext(Dispatchers.IO) {
            awakeActiveSync().firstOrNull {
                it.isInterrupt && it.interruptSlot == slot && !it.isCompleted
            }
        }

    /**
     * Called after changes made elsewhere were merged in (multi-user sync, a restore): the lists sort by the stored copy, and the other
     * user never sends these columns. Awake tasks only: a sleeping one is not in the pool and would skew the average.
     */
    suspend fun recalculateScheduleCache(): Int = withContext(Dispatchers.IO) { order.settle() }

    // ── Sleep / wake ──────────────────────────────────────────────────────────

    private suspend fun hiddenOf(all: List<Task>): Set<String>? = sleep.hidden(all, placeStore.links())

    /** The tasks that are shown somewhere — one place defines "the scheduling pool". */
    private suspend fun awakeActiveSync(): List<Task> = dao.getActiveTasksSync().let { sleep.awake(it, placeStore.links()) ?: it }

    /** The same as if [taskId] slept too: what a sleep is about to hide (7.98.22). */
    suspend fun getActiveTasksWithout(taskId: String): List<Task> = withContext(Dispatchers.IO) {
        val all = dao.getActiveTasksSync().onEach { if (it.id == taskId && !it.isAsleep) it.sleepUntilEpoch = Long.MAX_VALUE }
        sleep.awake(all, placeStore.links()) ?: all
    }

    /** For who asks something about places with the links as they are saved now. */
    suspend fun <R> withPlaces(read: (PlacedTasks, List<LinkRow>) -> R): R = withContext(Dispatchers.IO) { read(placed, placeStore.links()) }

    /**
     * Puts [taskId] (a task or a whole group) to sleep until [untilEpochMs].
     *
     * Saves the lag the task slept with ([FairAsker.lagOf], clamped to one
     * slice) so [wakeExpired] can restore it. Only the two sleep columns are
     * written, never the rest of the row — a group's children are not touched
     * at all; they disappear because their ancestor is asleep, and keep any sleep
     * of their own. Afterwards the remaining tasks' derived EEVDF state is
     * recomputed without the sleeper in the pool.
     *
     * The caller is responsible for stopping the timer first.
     *
     * @return false when the sleep, the slots or the fair box does not answer: nothing was changed.
     */
    suspend fun sleepTask(taskId: String, untilEpochMs: Long): Boolean = withContext(Dispatchers.IO) {
        // The lag it keeps must have its last run in it.
        val counted = port.call<Fields, Unit>(PRESSES_COUNTED, Fields.EMPTY, COUNT_MS)
        if (counted.orNull() == null) android.util.Log.w("TaskRepository", "$PRESSES_COUNTED did not get through: $counted")
        val all  = dao.getActiveTasksSync()
        val task = all.find { it.id == taskId } ?: return@withContext true
        if (task.isAsleep) return@withContext true
        // A task still waiting for a semaphore slot cannot be put to sleep: it is not
        // in the scheduler's pool, so there is no state to sleep from.
        val waiting = slots.waiting(all) ?: return@withContext false
        if (taskId in waiting) return@withContext true
        val hidden   = hiddenOf(all) ?: return@withContext false
        val siblings = listed(all, hidden, task.parentId)
        val lag = fair.lagOf(task, siblings) ?: return@withContext false
        dao.setSleep(taskId, untilEpochMs.coerceAtLeast(1L), lag)
        task.sleepUntilEpoch = untilEpochMs.coerceAtLeast(1L)
        task.sleepLag = lag
        // Sleeping RELEASES the slot; waking later is a fresh arrival at the back.
        if (task.semaphoreHeld || task.semaphoreQueuedAt != 0L) {
            dao.setSemaphoreSlot(taskId, false, 0L)
            task.semaphoreHeld = false
            task.semaphoreQueuedAt = 0L
        }
        sleep.awake(all, placeStore.links())?.let { order.settle(it) }
        task.parentId?.let { reconcileSemaphores(setOf(it)) }
        news.saved(taskId)
        true
    }

    /** Wakes [taskId] immediately (the Sleep tab's "wake now"), re-placing it like an expired sleeper. False when the sleep, the slots or the fair box does not answer: nothing was changed. */
    suspend fun wakeNow(taskId: String): Boolean = withContext(Dispatchers.IO) {
        val all  = dao.getActiveTasksSync().toMutableList()
        val task = all.find { it.id == taskId && it.isAsleep } ?: return@withContext true
        wakeAndPlace(all, listOf(task), clock.nowEpochMillis())
    }

    /**
     * The wake pass: every task whose own sleep has expired by [nowMs] (and whose
     * ancestors are awake) is placed back in its queue the way Linux places a
     * waking entity — vruntime restored from the lag it slept with, deadline
     * recomputed — and its sleep state cleared. Loops so a child whose own timer
     * expired while its group slept is placed right after the group wakes.
     *
     * Placement happens at the moment the pass notices the expiry. Nothing runs
     * while the app is closed, so sibling vruntimes cannot have moved: the result
     * is identical to placing at the exact expiry instant.
     *
     * @return the number of tasks woken (0 = nothing was due; callers skip any refresh).
     */
    suspend fun wakeExpired(nowMs: Long): Int = withContext(Dispatchers.IO) {
        val all = dao.getActiveTasksSync().toMutableList()
        val links = placeStore.links()
        var total = 0
        while (true) {
            val due = sleep.due(all, links, nowMs)
            if (due.isNullOrEmpty() || !wakeAndPlace(all, due, nowMs)) break      // no answer: the next pass tries again
            total += due.size
        }
        total
    }

    /**
     * Places [targets] (taken from [all], mutated in place) and persists: the sleep
     * state here, the VRT by the account, and the derived state of everything awake. Everything is asked before the first save:
     * false when the sleep, the slots or the fair box does not answer, and then nothing was stored.
     */
    private suspend fun wakeAndPlace(all: List<Task>, targets: List<Task>, nowMs: Long): Boolean {
        // What was hidden before, so a deadline / realtime task that this wake makes runnable can be announced below.
        val hiddenBefore = hiddenOf(all) ?: return false
        val dueAt = targets.associate { it.id to it.sleepUntilEpoch }       // the wake times, before the loop below clears them
        for (t in targets) {
            val hidden = hiddenOf(all) ?: return false
            val siblings = listed(all, hidden, t.parentId).filter { it.id != t.id }
            t.vruntime       = fair.wakeOf(t, t.sleepLag, siblings) ?: return false
            t.sleepUntilEpoch = 0L
            t.sleepLag        = 0.0
            // A woken task ARRIVES in its group: back of the queue, it does not get
            // its old slot back. (Under a group without a semaphore this clears both.)
            takeSlot(t, all, nowMs) ?: return false
        }
        val hiddenAfter = hiddenOf(all) ?: return false
        for (t in targets) {
            dao.wake(t.id)
            port.moveVrt(t.id, t.vruntime, MoveReason.WAKE, dueAt.getValue(t.id))
        }
        order.settle(all.filter { it.id !in hiddenAfter })
        targets.forEach { t ->
            dao.setSemaphoreSlot(t.id, t.semaphoreHeld, t.semaphoreQueuedAt)
        }
        news.saved(targets.map { it.id })

        // Class wake: a deadline / realtime task that was hidden and now is not just became runnable.
        // Announced only; whether it may preempt anything is task-wake's decision, not storage's.
        // Dated by when the wake time PASSED, not by when someone noticed: a wake from hours ago (the phone was off) must not look fresh.
        val byId = all.associateBy { it.id }
        all.filter { it.id in hiddenBefore && it.id !in hiddenAfter && isClassWakeCandidate(it) }
            .forEach {
                val above = placed.groupsHolding(all, placeStore.links(), setOf(it.id)).mapNotNull { id -> dueAt[id] }.maxOrNull()   // through another place than its home
                val at = ClassWakeTiming.wokeAt(it, byId, dueAt, above ?: nowMs)
                bus.publish(Topics.CLASS_TASK_WOKE, ClassWake(it.id, ClassWakeCause.SLEEP_EXPIRED, at), "task-storage")
            }
        return true
    }

    /** A task of the deadline or realtime class — a leaf, or a group with that class of its own. */
    private fun isClassWakeCandidate(t: Task): Boolean =
        !t.isCompleted &&
            (t.schedulerClass == "dl_sched_class" || t.schedulerClass == "rt_sched_class")

    // ── Semaphore ─────────────────────────────────────────────────────────────

    /**
     * [task] arrives in its parent: writes what the slots box gives it into the object; the caller saves it. Null when the box does not answer:
     * then it has no slot and stands at the back of the queue, and the next [reconcileSemaphores] gives it a slot or clears that.
     */
    private fun takeSlot(task: Task, all: List<Task>, nowMs: Long): SlotPlace? {
        val slot = slots.arrive(task, all, nowMs)
        task.semaphoreHeld     = slot?.held ?: false
        task.semaphoreQueuedAt = slot?.queuedAt ?: if (task.parentId == null) 0L else nowMs
        return slot
    }

    /**
     * Switching a semaphore ON: the oldest [Task.semaphoreLimit] existing children
     * become the first holders, the rest queue in creation order. Writes only the
     * slot columns of the children and is called BEFORE the group row is saved
     * with `semaphoreEnabled = true`, so the list never shows an in-between state.
     * [group] is the row about to be saved.
     */
    private suspend fun admitExistingChildren(group: Task) {
        val pool = dao.getActiveTasksSync().filter { it.id != group.id } + group
        slots.changes(pool, setOf(group.id)).orEmpty().forEach { dao.setSemaphoreSlot(it.id, it.held, it.queuedAt) }
    }

    /**
     * Brings the stored slot state back to the semaphore invariant for [only] groups
     * (null = every group): a release hands the freed slot to the OLDEST waiter, a
     * raised limit admits waiters at once, a lowered limit evicts nobody. An
     * admitted waiter is placed like a new arrival (vruntime = sibling average).
     *
     * Writes only the slot columns, the admitted waiters' vruntime, and the
     * scheduler cache — never a full row, so it can't clobber a running timer.
     *
     * When the sleep, the slots or the fair box does not answer, the rest is left for the next time.
     *
     * @return the number of tasks whose slot changed (0 = nothing to do).
     */
    suspend fun reconcileSemaphores(only: Set<String>? = null): Int = withContext(Dispatchers.IO) {
        val all     = dao.getActiveTasksSync()
        val changes = slots.changes(all, only)
        if (changes.isNullOrEmpty()) return@withContext 0
        val byId = all.associateBy { it.id }
        val done = ArrayList<SlotChange>()
        for (c in changes) {
            val t = byId[c.id] ?: continue
            t.semaphoreHeld     = c.held
            t.semaphoreQueuedAt = c.queuedAt
            if (c.held && c.fromQueue) {
                val hidden   = hiddenOf(all) ?: break   // t counts as awake now that it holds the slot
                val siblings = listed(all, hidden, t.parentId).filter { it.id != t.id }
                t.vruntime = fair.wakeOf(t, 0.0, siblings) ?: break
                port.moveVrt(t.id, t.vruntime, MoveReason.SLOT, c.queuedAt)
            }
            dao.setSemaphoreSlot(t.id, c.held, c.queuedAt)
            done += c
        }
        if (done.isEmpty()) return@withContext 0
        recalculateScheduleCache()
        news.saved(done.map { it.id })
        // Class wake: a deadline / realtime task that was queued behind the semaphore just got its slot.
        val slotNow = clock.nowEpochMillis()
        done.filter { it.held && it.fromQueue }
            .mapNotNull { byId[it.id] }
            .filter { isClassWakeCandidate(it) }
            .forEach { bus.publish(Topics.CLASS_TASK_WOKE, ClassWake(it.id, ClassWakeCause.SLOT_FREED, slotNow), "task-storage") }
        done.size
    }

    // ── Interrupt task ────────────────────────────────────────────────────────

    suspend fun getRunningTask(): Task? = withContext(Dispatchers.IO) { dao.getRunningTask() }

    /** Returns the INT-A interrupt task (legacy default slot). */
    suspend fun getInterruptTask(): Task? = withContext(Dispatchers.IO) { dao.getInterruptTask()?.takeIf { !it.isAsleep } }

    /** Returns the INT-B interrupt task. */
    suspend fun getInterruptTaskB(): Task? = withContext(Dispatchers.IO) { dao.getInterruptTaskB()?.takeIf { !it.isAsleep } }

    /**
     * Atomically clears all interrupt flags in [slot] then marks [task] as that slot's interrupt.
     * [slot] must be "A" or "B".
     */
    suspend fun setInterruptTask(task: Task, slot: String = "A") = withContext(Dispatchers.IO) {
        dao.clearInterruptsForSlot(slot)
        dao.update(task.copy(isInterrupt = true, interruptSlot = slot))
    }

    /** Clears interrupt flag for the given slot ("A" or "B"). */
    suspend fun clearInterruptTask(slot: String = "A") = withContext(Dispatchers.IO) {
        dao.clearInterruptsForSlot(slot)
    }

    /** Clears interrupt flags for ALL slots. */
    suspend fun clearAllInterruptTasks() = withContext(Dispatchers.IO) {
        dao.clearAllInterrupts()
    }

    // ── Backup / Restore ──────────────────────────────────────────────────────

    /** Returns every task (active + completed) for export. */
    suspend fun getAllTasksForBackup(): List<Task> = withContext(Dispatchers.IO) {
        dao.getAllTasksForBackup()
    }

    /**
     * Replaces the entire database with [tasks].
     * Runs inside a single IO coroutine so the DB is never left half-written.
     */
    suspend fun restoreFromBackup(tasks: List<Task>) = withContext(Dispatchers.IO) {
        dao.deleteAllTasks()
        for (task in tasks) {
            dao.insert(task)
        }
        // These rows went straight to the DAO: a backup from before v34 has no identity,
        // and one from elsewhere may hold reserved or duplicate numbers. Fix them up.
        repairIdentities()
        reconcileSemaphores()
    }

    /**
     * Live-sync variant of [restoreFromBackup].
     *
     * Differences from the regular backup restore:
     *  • Does NOT pause the timer or restart the app — the ViewModel handles
     *    any in-memory state update via [MultiUserSyncManager.importEvent].
     *  • Preserves `isRunning`, `accumulatedMs`, and `startTimeEpoch` as-is
     *    (they were serialised by [BackupManager.toSyncJson]).
     */
    suspend fun restoreFromSyncBackup(tasks: List<Task>) = withContext(Dispatchers.IO) {
        dao.stopAllRunning()   // clear stale flags before the replace
        dao.deleteAllTasks()
        for (task in tasks) {
            dao.insert(task)
        }
        // These rows went straight to the DAO: a backup from before v34 has no identity,
        // and one from elsewhere may hold reserved or duplicate numbers. Fix them up.
        repairIdentities()
        reconcileSemaphores()
    }

    private companion object {
        val PRESSES_COUNTED = Address("task-storage", "press.wait")
        const val COUNT_MS = 10_000L
    }
}
