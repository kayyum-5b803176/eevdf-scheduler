package com.eevdf.capabilities.tasklistscreen.screensnapshot

import android.content.SharedPreferences
import com.eevdf.capabilities.tasklistscreen.GroupExpandDelegate
import com.eevdf.capabilities.taskstorage.Task

/**
 * Screen snapshot: remembers which groups are open and which are closed, so something that opens groups
 * temporarily (the leaf locator) can put them back.
 *
 * It captures ONE thing — the open / closed state of the groups of one tab — and restores it. It does not know
 * why it was called and does not open or close anything on its own.
 *
 *  • [capture] reads the state the list renderer itself reads ([GroupExpandDelegate]) for the given tab and keeps
 *    it. The last 8 DIFFERENT states are kept ([SnapshotHistory]); a state that is already held is not stored
 *    twice, and the id of the one held comes back.
 *  • [restore] puts the groups of a snapshot back and forgets the snapshot. Only groups that still exist are
 *    touched, and only those whose state differs now; a group created since is left as it is.
 *
 * Each tab is its own list with its own open / closed state, so a snapshot belongs to one tab and restoring it
 * leaves the other tab alone.
 *
 * What is kept is saved in [prefs], so a snapshot taken before the app is closed can still be restored after.
 */
internal class ScreenSnapshot(
    private val prefs: SharedPreferences,
    private val groupExpand: GroupExpandDelegate,
    /** The tasks the screen is built from; the groups among them are the ones captured and restored. */
    private val tasks: () -> List<Task>,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val history = SnapshotHistory(initial = SnapshotCodec.decode(prefs.getString(KEY, null)))

    /**
     * Keeps the open / closed state of every group of [tab] as it is now and returns the snapshot's id (the id of
     * the one already held when the state is the same).
     */
    @Synchronized
    fun capture(tab: SnapshotTab): Long {
        val state = LinkedHashMap<String, Boolean>()
        tasks().filter { it.isGroup }.forEach { state[it.id] = groupExpand.isGroupExpanded(tab, it.id) }
        val id = history.add(tab, state, nowMs())
        save()
        return id
    }

    /**
     * Puts the groups of snapshot [id] back as they were captured and forgets the snapshot. False when no
     * such snapshot is held (already restored, replaced by newer ones, or never taken).
     */
    @Synchronized
    fun restore(id: Long): Boolean {
        val snapshot = history.remove(id) ?: return false
        val existing = tasks().filter { it.isGroup }.mapTo(HashSet()) { it.id }
        groupExpand.setGroupsExpanded(snapshot.tab, snapshot.groups.filterKeys { it in existing })
        save()
        return true
    }

    /** The newest snapshot held for [tab], or null. */
    @Synchronized
    fun latestId(tab: SnapshotTab): Long? = history.latest(tab)?.id

    /** What is held, oldest first (for tests and diagnostics). */
    @Synchronized
    fun held(): List<GroupStateSnapshot> = history.all()

    private fun save() {
        prefs.edit().putString(KEY, SnapshotCodec.encode(history.all())).apply()
    }

    private companion object {
        const val KEY = "screen_snapshot_history"
    }
}
