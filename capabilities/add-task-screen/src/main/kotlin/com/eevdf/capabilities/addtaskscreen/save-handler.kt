package com.eevdf.capabilities.addtaskscreen

import android.widget.Toast
import com.eevdf.capabilities.taskstorage.IdentityRules
import com.eevdf.capabilities.taskstorage.SemaphoreRules
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskLoadFactor
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.eventbus.WakeProfileSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Save for [AddTaskActivity]: checks everything in [TaskDraft] with the same rules the sheets use as you type, and when
 * something is wrong shows a short message and opens the sheet that holds it. Nothing is written until everything is fine.
 *
 *   • The load factor is computed from the three scales and a [TaskLoadFactor] side-table entry is persisted via
 *     TaskViewModel.saveLoadFactor after the Task row is written.
 *   • The task ID is pre-generated for new tasks so both writes reference the same ID; existing tasks keep theirs.
 */

/** Tells the person what is wrong and opens the sheet that holds it (the caller then returns). */
private fun AddTaskActivity.fail(message: String, open: (() -> Unit)? = null) {
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    open?.invoke()
}

internal fun AddTaskActivity.saveTask() {

    // ── Basic validation ──────────────────────────────────────────────────────
    val name = draft.name.trim()
    if (name.isEmpty()) {
        taskCard.entry.error = "Task name required"
        taskCard.entry.focus()
        return
    }

    // The chosen identity kind has no free number left (a 4,194,204-number pool, so this is practically unreachable):
    // there is nothing valid to save under.
    if (identityPoolFull) { fail("No free ID left for this kind") { reveal(Part.IDENTITY) }; return }

    val totalSeconds       = parseQuotaInput(draft.slice)
    val timeSliceInherited = draft.sliceInherited
    if (totalSeconds <= 0L) { fail("Please set a time slice > 0") { reveal(Part.SLICE) }; return }

    val priority    = draft.priority
    val description = draft.description.trim()

    // ── Load Factor — 3-scale human effort model (0–100) ──────────────────────
    //
    // Pre-generate the task ID here so the [TaskLoadFactor] side table entry can reference it before the Task row is
    // inserted. Existing tasks reuse their stored ID unchanged.
    val taskId = existingTask?.id ?: UUID.randomUUID().toString()

    val isLoadFactorEnabled = draft.loadManual
    val lfCognitive         = draft.cognitive
    val lfPhysical          = draft.physical
    val lfEmotional         = draft.emotional

    // Manual: compute fresh from the scales. Auto (inherited): carry the propagated value that is already stored in
    // Task.loadFactor (a new task that has never had a parent falls back to the midpoint so the EWMA starts neutral).
    val loadFactor: Double = if (isLoadFactorEnabled)
        TaskLoadFactor.compute(lfCognitive, lfPhysical, lfEmotional)
    else
        existingTask?.loadFactor ?: TaskLoadFactor.DEFAULT_LOAD

    val loadFactorInherited = !isLoadFactorEnabled

    val isGroup  = if (groupsEnabled) draft.isGroup else false
    val parentId: String? = if (groupsEnabled) draft.parentId else null

    // A task saved into a FULL semaphore group is hidden at once (it waits for a slot), so say so instead of letting it
    // silently vanish after the save.
    val willQueue = parentId != null && parentId != existingTask?.parentId &&
        !SemaphoreRules.admitsImmediately(
            parentId, viewModel.activeTasksIncludingSleeping.value ?: emptyList(), excludeId = existingTask?.id,
        )

    // ── Task type / notice ────────────────────────────────────────────────────
    val selectedTaskType = draft.taskType
    val notice = selectedTaskType == "NOTIFICATION"
    if (notice) {
        val problem = TaskChecks.delay(draft.delay) ?: TaskChecks.delay(draft.rest)
            ?: draft.repeat.takeIf { it.isNotBlank() }?.let { TaskChecks.whole(it, 0, 12) }
        if (problem != null) { fail(problem) { reveal(Part.RUN_CYCLE) }; return }
    }
    val notifDelaySecs = if (notice) parseDelayInput(draft.delay) else 0L
    val notifRestSecs  = if (notice) parseDelayInput(draft.rest) else 0L
    val notifRepeat    = if (notice) (draft.repeat.toIntOrNull() ?: 0).coerceIn(0, 12) else 0
    // resumeType is global — read for every task type.
    val resumeType = draft.resume

    // ── Interrupt slot ────────────────────────────────────────────────────────
    val interruptEnabled = draft.interrupt
    val interruptSlotIsB = interruptEnabled && draft.interruptSlotB

    // ── Pinned share ──────────────────────────────────────────────────────────
    val pinnedShareRaw = draft.share.trim().toDoubleOrNull()
    val pinnedShare: Double? = if (pinnedShareRaw != null) {
        val problem = TaskChecks.share(draft.share, otherPinned())
        if (problem != null) { fail(problem) { reveal(Part.SHARE) }; return }
        "%.2f".format(pinnedShareRaw.coerceIn(0.01, 99.99)).toDouble()
    } else if (draft.share.isNotBlank()) {
        fail("Pinned share must be a number like 12.5") { reveal(Part.SHARE) }
        return
    } else null

    val internalWeight: Double? = if (pinnedShare != null) draft.autoWeight else null

    // ── Quota limit ───────────────────────────────────────────────────────────
    val (quotaSeconds, quotaPeriodSeconds) = readQuota()
        ?: run {
            fail(TaskChecks.quota(draft.quota, draft.period) ?: "Quota is not valid") { reveal(Part.QUOTA) }
            return
        }

    // ── Sleep duration (moon icon) ────────────────────────────────────────────
    val sleepSeconds = readSleepSeconds()
        ?: run { fail("Enter a sleep time — try 30m, 2h, 1d4h (1s–365d)") { reveal(Part.SLEEP) }; return }

    // ── Semaphore (group admission control) ───────────────────────────────────
    val semaphore = readSemaphore()
        ?: run { fail("Slots: enter a whole number from ${semaphoreRange()}") { reveal(Part.SEMAPHORE) }; return }

    // ── Scheduler class ───────────────────────────────────────────────────────
    val schedulerClass: String = if (draft.schedulerOn) draft.schedulerClass else "fair_sched_class"

    var dlRuntimeSeconds  = 0L
    var dlDeadlineSeconds = 0L
    var dlPeriodSeconds   = 0L

    if (schedulerClass == "dl_sched_class") {
        val problem = TaskChecks.deadline(draft.dlRuntime, draft.dlDeadline, draft.dlPeriod)
        if (problem != null) { fail(problem) { reveal(Part.CLASS) }; return }
        val rawPeriod = parseQuotaInput(draft.dlPeriod)
        dlRuntimeSeconds  = parseQuotaInput(draft.dlRuntime)
        dlDeadlineSeconds = parseQuotaInput(draft.dlDeadline)
        dlPeriodSeconds   = if (rawPeriod > 0L) rawPeriod else dlDeadlineSeconds
    }

    val dlPeriodStartEpoch    = pendingDlPeriodStartEpoch
    val dlRuntimeUsedReset    = dlPeriodStartEpoch != 0L

    // ── RT fields ─────────────────────────────────────────────────────────────
    var rtPriority            = 50
    var rtPolicy              = "RR"
    var rtActiveDays          = 0
    var rtActivationHour      = 0
    var rtActivationMinute    = 0
    var rtActivationSecond    = 0
    var rtSliceTimeoutSeconds = 0L

    if (schedulerClass == "rt_sched_class") {
        rtPriority = draft.rtPriority
        rtPolicy   = draft.rtPolicy
        rtActiveDays = draft.rtDays
        val problem = TaskChecks.realtime(Integer.bitCount(rtActiveDays)) ?: TaskChecks.activation(draft.rtActivation)
            ?: TaskChecks.duration(draft.rtTimeout, required = false)
        if (problem != null) { fail(problem) { reveal(Part.CLASS) }; return }
        val (hh, mm, ss) = parseActivation(draft.rtActivation) ?: Triple(0, 0, 0)
        rtActivationHour = hh; rtActivationMinute = mm; rtActivationSecond = ss
        // Empty reads as the smallest timeout (1 s), as before.
        rtSliceTimeoutSeconds = parseQuotaInput(draft.rtTimeout).coerceIn(1L, 604_800L)

        RtScheduler.clearRrState(prefs)
    }

    // ── Assemble and persist — Task ───────────────────────────────────────────
    if (existingTask != null) {
        val updated = existingTask!!.copy(
            name                = name,
            description         = description,
            priority            = priority,
            loadFactor          = loadFactor,
            loadFactorInherited = loadFactorInherited,
            timeSliceSeconds    = totalSeconds,
            timeSliceInherited  = timeSliceInherited,
            isGroup             = isGroup,
            parentId            = parentId,
            taskType            = selectedTaskType,
            notificationDelaySeconds = notifDelaySecs,
            notificationRestSeconds  = notifRestSecs,
            notificationRepeatCount  = notifRepeat,
            resumeType               = resumeType,
            pinnedShare         = pinnedShare,
            internalWeight      = internalWeight,
            quotaSeconds        = quotaSeconds,
            quotaPeriodSeconds  = quotaPeriodSeconds,
            sleepDurationSeconds = sleepSeconds,
            semaphoreEnabled    = semaphore.enabled,
            semaphoreLimit      = semaphore.limit,
            schedulerClass      = schedulerClass,
            dlRuntimeSeconds    = dlRuntimeSeconds,
            dlDeadlineSeconds   = dlDeadlineSeconds,
            dlPeriodSeconds     = dlPeriodSeconds,
            dlPeriodStartEpoch  = dlPeriodStartEpoch,
            dlRuntimeUsedSeconds = if (dlRuntimeUsedReset) 0L else existingTask!!.dlRuntimeUsedSeconds,
            rtPriority          = rtPriority,
            rtPolicy            = rtPolicy,
            rtActiveDays        = rtActiveDays,
            rtActivationHour    = rtActivationHour,
            rtActivationMinute  = rtActivationMinute,
            rtActivationSecond  = rtActivationSecond,
            rtSliceTimeoutSeconds = rtSliceTimeoutSeconds,
            // The full-row write below must AGREE with the assignment: a stale isInterrupt = false here, landing
            // after the assignment, used to undo it ("the interrupt never sticks").
            isInterrupt         = interruptEnabled,
            interruptSlot       = if (interruptEnabled) (if (interruptSlotIsB) "B" else "A") else existingTask!!.interruptSlot,
        )
        when {
            interruptEnabled && interruptSlotIsB                        -> viewModel.assignInterruptTaskB(updated)
            interruptEnabled                                             -> viewModel.assignInterruptTask(updated)
            // Toggle turned OFF on a task that WAS an interrupt: judged by the stored task, not by `updated`
            // (whose flag now follows the toggle).
            existingTask!!.isInterrupt && existingTask!!.interruptSlot == "B" -> viewModel.clearInterruptTaskB()
            existingTask!!.isInterrupt                                        -> viewModel.clearInterruptTask()
        }
        // The identity is owned by the repository: TaskDao.update keeps the stored one, so a task
        // update can never overwrite it. Only the KIND is the person's to change, and that is done
        // FIRST and in a scope of its own — the update below is the slow part (it propagates to
        // children, re-syncs weights, refreshes the schedule) and finish() at the end of this
        // function clears this screen's view model, which used to cancel a kind change queued
        // behind it. The two can run in either order.
        val oldKind = IdentityRules.parse(existingTask!!.identity)?.kind
        android.util.Log.i("EEVDF-Identity", "save ${existingTask!!.id}: stored=${existingTask!!.identity} selected=${draft.kind.key} -> " +
            if (oldKind != draft.kind) "change kind" else "kind unchanged")
        if (oldKind != draft.kind) viewModel.changeIdentityKind(existingTask!!.id, draft.kind)
        viewModel.updateTask(updated)
    } else {
        val task = Task(
            id                  = taskId,              // pre-generated above
            name                = name,
            description         = description,
            priority            = priority,
            loadFactor          = loadFactor,
            loadFactorInherited = loadFactorInherited,
            timeSliceSeconds    = totalSeconds,
            timeSliceInherited  = timeSliceInherited,
            remainingSeconds    = totalSeconds,
            identity            = identityForSave(),
            isGroup             = isGroup,
            parentId            = parentId,
            taskType            = selectedTaskType,
            notificationDelaySeconds = notifDelaySecs,
            notificationRestSeconds  = notifRestSecs,
            notificationRepeatCount  = notifRepeat,
            resumeType               = resumeType,
            pinnedShare         = pinnedShare,
            internalWeight      = internalWeight,
            quotaSeconds        = quotaSeconds,
            quotaPeriodSeconds  = quotaPeriodSeconds,
            sleepDurationSeconds = sleepSeconds,
            semaphoreEnabled    = semaphore.enabled,
            semaphoreLimit      = semaphore.limit,
            schedulerClass      = schedulerClass,
            dlRuntimeSeconds    = dlRuntimeSeconds,
            dlDeadlineSeconds   = dlDeadlineSeconds,
            dlPeriodSeconds     = dlPeriodSeconds,
            dlPeriodStartEpoch  = dlPeriodStartEpoch,
            rtPriority          = rtPriority,
            rtPolicy            = rtPolicy,
            rtActiveDays        = rtActiveDays,
            rtActivationHour    = rtActivationHour,
            rtActivationMinute  = rtActivationMinute,
            rtActivationSecond  = rtActivationSecond,
            rtSliceTimeoutSeconds = rtSliceTimeoutSeconds,
            // Inserted WITH its interrupt flag: the assignment below runs in parallel with the insert and is a
            // no-op on a row that is not there yet.
            isInterrupt         = interruptEnabled,
            interruptSlot       = if (interruptSlotIsB) "B" else "A",
        )
        viewModel.addTask(task)
        when {
            interruptEnabled && interruptSlotIsB -> viewModel.assignInterruptTaskB(task)
            interruptEnabled                      -> viewModel.assignInterruptTask(task)
        }
    }

    // ── Persist load factor side table ────────────────────────────────────────
    //
    // The entry is always written (REPLACE semantics in the DAO) so that:
    //   • When enabled = true  → slider values + computed load factor are stored.
    //   • When enabled = false → inherited slider snapshot is stored, giving the
    //     edit form a pre-filled starting point if the user later enables the toggle.
    //     The actual load factor double is propagated by the repository instead.
    viewModel.saveLoadFactor(
        TaskLoadFactor(
            taskId    = taskId,
            cognitive = lfCognitive,
            physical  = lfPhysical,
            emotional = lfEmotional,
            enabled   = isLoadFactorEnabled,
        )
    )

    // The wake profile goes to task-wake over the bus, and only when the person changed it. A scope
    // of its own: finish() below cancels lifecycleScope before the publish could complete.
    if (!isGroup && draft.wake != loadedWakeProfile) {
        val change = WakeProfileSet(taskId, draft.wake)
        CoroutineScope(Dispatchers.Default).launch { bus.publish(Topics.WAKE_PROFILE_SET, change, "add-task-screen") }
    }

    if (willQueue) Toast.makeText(this, "Queued: waiting for a slot", Toast.LENGTH_SHORT).show()
    finish()
}
