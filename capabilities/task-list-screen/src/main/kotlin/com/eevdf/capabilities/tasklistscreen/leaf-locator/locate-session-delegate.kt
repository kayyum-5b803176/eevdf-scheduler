package com.eevdf.capabilities.tasklistscreen.leaflocator

import android.content.SharedPreferences
import androidx.lifecycle.Observer
import androidx.lifecycle.viewModelScope
import com.eevdf.capabilities.tasklistscreen.TaskViewModel
import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab
import com.eevdf.capabilities.taskstorage.Task
import kotlinx.coroutines.launch

/**
 * Owns the one located preempt that can be running ([LocateSessionState]): starts it, follows the user from tab to
 * tab, and ends it by putting the groups back.
 *
 *  • [begin] — Preempt was pressed for a woken task: the locator opens what it needs on the tab in use and selects.
 *    A session that was already running ends first, so its groups go back before the new one opens its own.
 *  • The session ends — groups restored from the snapshot — when the current task is no longer the woken task or
 *    something inside it (the card was closed, or another task was picked). That is the same rule `task-wake` uses
 *    to end the wake and go back to the old task, so the two always end together.
 *  • [onTabChanged] — each tab has its own open / closed groups, so on a switch the old tab's groups are put back and
 *    the woken task is located again on the new tab; a tab with no cards (Completed) only gets the restore. Locating
 *    again can pick another leaf of a woken group (Queue remembers a last leaf, Schedule takes the first): that is the
 *    swap, and it stays inside the woken group, so it does not end the session. When the new tab has no leaf the
 *    current task is kept, nothing is shown, and the groups of that tab are left as they were.
 *
 * Everything runs on the main thread (the locator is a main-thread tool and these are called from it), so no two of
 * these can interleave. The session is saved, so a restart cannot strand open groups: once startup recovery has put the
 * selection back, a saved session whose woken task is no longer current is ended first thing.
 */
internal class LocateSessionDelegate(
    private val prefs: SharedPreferences,
    private val vm: TaskViewModel,
) {
    private var session: LocateSessionState? = LocateSessionCodec.decode(prefs.getString(KEY, null))

    private val currentObserver = Observer<Task?> { current ->
        val s = session ?: return@Observer
        val byId = (vm.activeTasks.value ?: return@Observer).associateBy { it.id }   // tasks not loaded yet: cannot tell
        if (LocateSessionRules.isOver(s, current?.id) { byId[it]?.parentId }) end()
    }

    /** Starts following the current task, once startup recovery has put the selection back. */
    fun start() {
        vm.viewModelScope.launch {
            vm.recoveryDone.await()
            val s = session
            if (s != null) {
                val byId = vm.repository.getActiveTasksSync().associateBy { it.id }
                if (LocateSessionRules.isOver(s, vm.currentTask.value?.id) { byId[it]?.parentId }) end()
            }
            vm.currentTask.observeForever(currentObserver)
        }
    }

    /** Preempt was pressed for [targetId]: locate it on the tab in use and keep a session for putting the groups back. */
    suspend fun begin(targetId: String): LocateResult {
        end()
        val result = vm.leafLocator.locate(targetId)
        if (result is LocateResult.Selected) set(LocateSessionState(targetId, vm.leafLocator.currentTab(), result.snapshotId))
        return result
    }

    /** The user switched to tab [tabIndex] (0 Queue, 1 Schedule, 2 Completed). */
    fun onTabChanged(tabIndex: Int) {
        val s = session ?: return
        val newTab = LocateSessionRules.tabOfIndex(tabIndex)
        val change = LocateSessionRules.onTabChange(s, newTab)
        if (change is TabChange.NoChange) return
        vm.viewModelScope.launch {
            s.snapshotId?.let { vm.screenSnapshot.restore(it) }
            set(s.copy(tab = null, snapshotId = null))
            if (change is TabChange.RestoreThenLocate) {
                // No toast: the user did not ask for anything here, and the current task stays if nothing is found.
                val result = vm.leafLocator.locate(s.targetId, change.tab, toast = false)
                if (result is LocateResult.Selected) set(s.copy(tab = change.tab, snapshotId = result.snapshotId))
            }
        }
    }

    /** Puts the groups back and forgets the session. Does nothing when none is running. */
    private fun end() {
        val s = session ?: return
        s.snapshotId?.let { vm.screenSnapshot.restore(it) }
        set(null)
    }

    private fun set(s: LocateSessionState?) {
        session = s
        prefs.edit().putString(KEY, LocateSessionCodec.encode(s)).apply()
    }

    private companion object {
        const val KEY = "locate_session"
    }
}
