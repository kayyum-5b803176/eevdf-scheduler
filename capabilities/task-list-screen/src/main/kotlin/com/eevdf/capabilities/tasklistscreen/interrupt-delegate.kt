package com.eevdf.capabilities.tasklistscreen

import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.eevdf.capabilities.countdowntimer.IntButtonState
import com.eevdf.capabilities.taskstorage.Task
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Owns INT-A / INT-B interrupt slot assignment, navigation, and the derived
 * [intButtonState] mediator that the UI reads for button label + colour.
 *
 * Adding a new interrupt slot (e.g. INT-C):
 *  1. Add _interruptTaskC field + assign/clear/jump methods here.
 *  2. The per-tab return-to persistence is slot-agnostic (keyed by "tab|slot"),
 *     so no new saved-state field is needed — just pass "C" as the slot label.
 *  3. Update [intButtonState] to include the new slot.
 *  No timer logic, CRUD, or scheduler code is touched.
 */
internal class InterruptDelegate(private val vm: TaskViewModel) {

    // ── Active slot ───────────────────────────────────────────────────────────

    private val _activeInterruptSlot = MutableLiveData<String>("A")
    val activeInterruptSlot: LiveData<String> = _activeInterruptSlot

    /** Toggles the active INT button slot between "A" and "B". */
    fun toggleInterruptSlot() {
        _activeInterruptSlot.value =
            if (_activeInterruptSlot.value == "A") "B" else "A"
    }

    // ── Interrupt task LiveData ───────────────────────────────────────────────

    private val _interruptTask  = MutableLiveData<Task?>(null)
    val interruptTask: LiveData<Task?> = _interruptTask    // kept for compat (= INT-A)

    private val _interruptTaskB = MutableLiveData<Task?>(null)
    val interruptTaskB: LiveData<Task?> = _interruptTaskB

    // ── Saved-card state (per TAB + per SLOT, DB-backed) ──────────────────────
    //
    // The "return-to" task for an interrupt jump is now tracked per (tab, slot):
    //   ("queue","A") ("queue","B") ("schedule","A") ("schedule","B")
    //
    // This in-memory map is a fast cache mirroring the interrupt_return DB table.
    // On a cold start it is empty; the first INT-back tap in a cell reads the DB
    // (restorePersistedReturn) so the saved task survives an app reboot.
    //
    // RULE: only NON-interrupt tasks are ever stored here. An INT task can never
    // become another slot's return-to target.
    private val savedReturnByCell = HashMap<String, Task?>()
    /** Parallel to [savedReturnByCell] — which placement each saved task was viewed through. */
    private val savedReturnRefByCell = HashMap<String, TaskInstanceRef?>()

    private fun cellKey(tab: Int, slot: String): String {
        val tabName = if (tab == 1) com.eevdf.capabilities.taskstorage.InterruptReturnEntry.TAB_SCHEDULE
                      else          com.eevdf.capabilities.taskstorage.InterruptReturnEntry.TAB_QUEUE
        return "$tabName|$slot"
    }

    private fun tabName(tab: Int): String =
        if (tab == 1) com.eevdf.capabilities.taskstorage.InterruptReturnEntry.TAB_SCHEDULE
        else          com.eevdf.capabilities.taskstorage.InterruptReturnEntry.TAB_QUEUE

    /**
     * Records [task] as the return-to for [tab] + [slot], in memory and in the DB.
     *
     * Only a real, non-interrupt task is ever stored. Passing null or an interrupt
     * task is a NO-OP: it leaves whatever is already remembered exactly as it is.
     * (It used to CLEAR the cell, which is how an INT-A → INT-B switch, or a tap on
     * an empty card after an expiry, silently wiped the memory.) The only things
     * that remove a memory are [clearReturn] — consumed by a successful INT-back, or
     * the remembered task no longer existing — and the repository's delete path.
     *
     * [ref] is the placement it was actually being viewed through — saved
     * IN-MEMORY ONLY (there's no DB column for it, so a return-to saved right
     * before a reboot falls back to the real placement; every other case is
     * fully preserved). See [TaskInstanceRef]'s KDoc: without this, jumping
     * back from an interrupt always returned to the task's real position, not
     * the hardlink/symlink it was actually running as before the interrupt.
     */
    private fun saveReturn(
        tab: Int,
        slot: String,
        task: Task?,
        ref: TaskInstanceRef? = task?.let { TaskInstanceRef.real(it) },
    ) {
        if (task == null || task.isInterrupt) return
        val key = cellKey(tab, slot)
        savedReturnByCell[key] = task
        savedReturnRefByCell[key] = ref
        val id = task.id
        vm.viewModelScope.launch { vm.repository.saveInterruptReturn(tabName(tab), slot, id) }
    }

    /** Removes the remembered return-to for [tab] + [slot] (memory and DB). */
    private fun clearReturn(tab: Int, slot: String) {
        val key = cellKey(tab, slot)
        savedReturnByCell[key] = null
        savedReturnRefByCell[key] = null
        vm.viewModelScope.launch { vm.repository.clearInterruptReturn(tabName(tab), slot) }
    }

    /** What an INT-back tap finds in a (tab, slot) cell. */
    private sealed class SavedReturn {
        /** Nothing remembered (never saved, deleted, or consumed). */
        object None : SavedReturn()
        /** Remembered, but the task is not visible right now (completed / sleeping / waiting). Memory is KEPT. */
        class Hidden(val task: Task) : SavedReturn()
        /** Remembered and visible — safe to return to, through [ref]. */
        class Ready(val task: Task, val ref: TaskInstanceRef?) : SavedReturn()
    }

    /**
     * Looks up the return-to for [tab] + [slot] and hands the result to [onReady].
     *
     * Fast path (synchronous): the in-memory cache holds a task that is still in
     * the visible pool. Anything else goes through [resolveSavedReturn], which
     * reads the DB (this is also the cold-start-after-reboot path).
     *
     * Visibility is checked on EVERY tap, never remembered: a sleeping task that
     * wakes up becomes returnable again with no extra work.
     */
    private fun withSavedReturn(tab: Int, slot: String, onReady: (SavedReturn) -> Unit) {
        val key = cellKey(tab, slot)
        if (savedReturnByCell.containsKey(key)) {
            val cached = savedReturnByCell[key]
            if (cached == null) { onReady(SavedReturn.None); return }
            val live = vm.activeTasks.value?.firstOrNull { it.id == cached.id }
            if (live != null && !live.isInterrupt) {
                onReady(SavedReturn.Ready(cached, savedReturnRefByCell[key]))
                return
            }
        }
        vm.viewModelScope.launch { onReady(resolveSavedReturn(tab, slot)) }
    }

    private suspend fun resolveSavedReturn(tab: Int, slot: String): SavedReturn {
        val key = cellKey(tab, slot)
        val savedId = savedReturnByCell[key]?.id
            ?: vm.repository.getInterruptReturnTaskId(tabName(tab), slot)
        if (savedId == null) {
            savedReturnByCell[key] = null
            savedReturnRefByCell[key] = null
            return SavedReturn.None
        }
        val task = vm.repository.getTaskById(savedId)
        // Deleted → the memory has nothing to point at, remove it. A task that has
        // since been made an interrupt task can't be a return-to either (rule: only
        // non-interrupt tasks are stored here). Everything else is KEPT.
        if (task == null || task.isInterrupt) {
            clearReturn(tab, slot)
            return SavedReturn.None
        }
        val visible = vm.repository.getActiveTasksSync().any { it.id == savedId }
        val ref = savedReturnRefByCell[key] ?: TaskInstanceRef.real(task)
        savedReturnByCell[key] = task
        savedReturnRefByCell[key] = ref
        return if (visible) SavedReturn.Ready(task, ref) else SavedReturn.Hidden(task)
    }

    /** Short human reason a remembered task can't be returned to right now. */
    private fun hiddenReason(task: Task): String = when {
        task.isCompleted -> "completed"
        task.isAsleep    -> "sleeping"
        else             -> "waiting"
    }

    // ── Derived button state ──────────────────────────────────────────────────

    /**
     * Combines activeInterruptSlot + interrupt tasks into a single settled value
     * that the UI observes.  No race window between two separate LiveData reads.
     */
    val intButtonState: MediatorLiveData<IntButtonState> =
        MediatorLiveData<IntButtonState>().apply {
            fun derive() {
                val slot    = _activeInterruptSlot.value ?: "A"
                val hasTask = if (slot == "A") _interruptTask.value != null
                              else              _interruptTaskB.value != null
                value = IntButtonState(slot = slot, hasTask = hasTask)
            }
            addSource(_activeInterruptSlot) { derive() }
            addSource(_interruptTask)       { derive() }
            addSource(_interruptTaskB)      { derive() }
        }

    // ── DB init helpers ───────────────────────────────────────────────────────

    /** Called from ViewModel init{} after DB lookup. */
    fun postInterruptTask(task: Task?)  { _interruptTask.postValue(task)  }
    fun postInterruptTaskB(task: Task?) { _interruptTaskB.postValue(task) }

    // ── Assignment ────────────────────────────────────────────────────────────

    /**
     * Assigning / clearing runs in a scope of its OWN, deliberately not viewModelScope: the Add / Edit screen
     * calls these right before it finishes, which clears ITS view model and cancels everything in its
     * viewModelScope — so the assignment was dropped before it reached the database (same trap, same remedy
     * as TaskViewModel.changeIdentityKind).
     */
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun assignInterruptTask(task: Task) = persistScope.launch {
        vm.repository.setInterruptTask(task, slot = "A")
        _interruptTask.postValue(task.copy(isInterrupt = true, interruptSlot = "A"))
        vm.refreshSchedule()
    }

    fun assignInterruptTaskB(task: Task) = persistScope.launch {
        vm.repository.setInterruptTask(task, slot = "B")
        _interruptTaskB.postValue(task.copy(isInterrupt = true, interruptSlot = "B"))
        vm.refreshSchedule()
    }

    fun clearInterruptTask() = persistScope.launch {
        vm.repository.clearInterruptTask(slot = "A")
        _interruptTask.postValue(null)
        vm.refreshSchedule()
    }

    fun clearInterruptTaskB() = persistScope.launch {
        vm.repository.clearInterruptTask(slot = "B")
        _interruptTaskB.postValue(null)
        vm.refreshSchedule()
    }

    // ── Jump logic ────────────────────────────────────────────────────────────

    /** Dispatches to the currently active slot. */
    fun jumpToInterrupt() {
        if (_activeInterruptSlot.value == "B") jumpToInterruptB() else jumpToInterruptA()
    }

    fun jumpToInterruptA() = jumpToInterruptSlot(_interruptTask,  "A")
    fun jumpToInterruptB() = jumpToInterruptSlot(_interruptTaskB, "B")

    /**
     * Core jump logic shared by both slots, per-tab + per-slot.
     *
     * Each slot owns its OWN memory. Switching INT-A ↔ INT-B never copies or
     * clears anything.
     *
     *  - Not on this slot's interrupt task → JUMP: remember the card's task for
     *    THIS tab + slot (only if it is a real, non-interrupt task), then seat the
     *    interrupt task. If the card is empty because the task just expired, the
     *    expired task is remembered instead. If the card is on the OTHER slot's
     *    interrupt task, or there's nothing to remember, the memory is untouched.
     *  - Already on this slot's interrupt task → INT-back: return to the remembered
     *    task if it is visible. Otherwise the card STAYS where it is, the memory is
     *    kept, and a toast says why. The card is never closed by an INT tap.
     */
    private fun jumpToInterruptSlot(
        interruptLiveData: MutableLiveData<Task?>,
        slotLabel:         String
    ) {
        val interrupt = interruptLiveData.value
            ?: vm.activeTasks.value?.firstOrNull {
                it.isInterrupt && it.interruptSlot == slotLabel && !it.isCompleted
            }
            ?: run {
                vm._toastMessage.value = "No INT-$slotLabel task assigned"
                return
            }
        if (interruptLiveData.value == null) interruptLiveData.value = interrupt

        // Captured now: the tab can change before an async lookup finishes.
        val tab     = vm.activeTab
        val current = vm.currentTask.value
        if (current?.id == interrupt.id) {
            // ── INT-back: return to this tab + slot's remembered task ───────────
            withSavedReturn(tab, slotLabel) { saved ->
                when (saved) {
                    is SavedReturn.Ready -> {
                        val back = saved.task
                        // A return-to is consumed once used.
                        clearReturn(tab, slotLabel)
                        vm.pauseTimer()
                        // Preserve the interrupt reference with its live remaining time.
                        vm.currentTask.value?.let { paused -> interruptLiveData.value = paused }
                        // Restore through the SAME placement it was running as
                        // before the interrupt — not silently the real one.
                        vm.currentTaskOwner.set(back, saved.ref)
                        vm._timerSeconds.value = back.remainingSeconds
                        vm._toastMessage.value = "Returned to \"${back.name}\""
                    }
                    is SavedReturn.Hidden -> {
                        // Card, timer and memory all stay exactly as they are.
                        vm._toastMessage.value =
                            "INT-$slotLabel's saved task \"${saved.task.name}\" is " +
                            "${hiddenReason(saved.task)} — nothing to return to"
                    }
                    SavedReturn.None -> {
                        vm._toastMessage.value = "INT-$slotLabel has no saved task to return to"
                    }
                }
            }
        } else {
            // ── JUMP: remember the card's task (if eligible) then seat the INT task ─
            // Read the just-expired task BEFORE pauseTimer(): pauseTimer() →
            // stopAlarmSound() re-seats it and then clears these fields. Only trusted
            // while the expiry alarm is still up, so a stale value left behind can't
            // be remembered by mistake.
            val expired    = if (vm._alarmTaskName.value != null) vm.taskToRestoreAfterExpire else null
            val expiredRef = vm.taskToRestoreAfterExpireRef
            // pauseTimer FIRST so _timerSeconds is flushed into
            // currentTask.remainingSeconds and persisted, making the saved
            // return-to reflect the live countdown at tap time.
            vm.pauseTimer()
            val onCard = vm.currentTask.value ?: current
            when {
                // Real task on the card → remember it. An INT task on the card
                // (INT-A ↔ INT-B switch) is ignored by saveReturn: memory untouched.
                onCard != null  -> saveReturn(tab, slotLabel, onCard, vm.currentInstanceRef.value)
                // Empty card because the task just expired → remember that task.
                expired != null -> saveReturn(tab, slotLabel, expired, expiredRef)
            }
            val freshInterrupt = vm.activeTasks.value
                ?.firstOrNull { it.isInterrupt && it.interruptSlot == slotLabel && !it.isCompleted }
                ?: interrupt
            interruptLiveData.value = freshInterrupt
            vm.currentTaskOwner.set(freshInterrupt)
            vm._timerSeconds.value  = freshInterrupt.remainingSeconds
            vm._toastMessage.value  = "Jumped to INT-$slotLabel: \"${freshInterrupt.name}\""
        }
    }
}
