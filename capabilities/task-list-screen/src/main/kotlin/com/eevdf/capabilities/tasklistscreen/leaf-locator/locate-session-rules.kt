package com.eevdf.capabilities.tasklistscreen.leaflocator

import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab

/**
 * One located preempt, from the moment [LeafLocator] put the woken task on screen until the groups are put back.
 *
 *  • [targetId] — the task that woke (a leaf or a group). It stands for itself and everything inside it.
 *  • [tab] / [snapshotId] — the tab whose groups were opened for it and the snapshot to restore them from; both null
 *    while no tab holds an open snapshot (the user is on a tab with no cards, or there was no leaf on this tab).
 */
internal data class LocateSessionState(val targetId: String, val tab: SnapshotTab?, val snapshotId: Long?)

/** What a switch of tab asks of a running session. */
internal sealed class TabChange {
    /** The tab is the one already open (or there is nothing held to put back): do nothing. */
    object NoChange : TabChange()
    /** Put the old tab's groups back; the new tab has no cards, so there is nothing to locate there. */
    object RestoreOnly : TabChange()
    /** Put the old tab's groups back (when a snapshot is held), then snapshot and locate again on [tab]. */
    data class RestoreThenLocate(val tab: SnapshotTab) : TabChange()
}

/**
 * The pure decisions of a located preempt. No Android, no state: what they promise can be tested without a phone.
 */
internal object LocateSessionRules {

    /** The screen's tabs by position: 0 Queue, 1 Schedule — the only two that show cards. Anything else has none. */
    fun tabOfIndex(index: Int): SnapshotTab? = when (index) {
        0    -> SnapshotTab.QUEUE
        1    -> SnapshotTab.SCHEDULE
        else -> null
    }

    /**
     * The session is over when the current task is no longer the woken task or something inside it: the card was
     * closed (nothing is current) or another task was picked. Moving to another leaf of the same woken group — what a
     * tab switch can do — is not the end. [parentOf] answers a task's parent id.
     */
    fun isOver(session: LocateSessionState, currentId: String?, parentOf: (String) -> String?): Boolean =
        !LeafPick.isWithin(currentId, session.targetId, parentOf)

    /** What switching to [newTab] (null = a tab with no cards) asks of [session]. */
    fun onTabChange(session: LocateSessionState, newTab: SnapshotTab?): TabChange = when {
        newTab != null && session.tab == newTab && session.snapshotId != null -> TabChange.NoChange
        newTab == null -> if (session.snapshotId != null) TabChange.RestoreOnly else TabChange.NoChange
        else -> TabChange.RestoreThenLocate(newTab)
    }
}

/** The text form of a session, for SharedPreferences. A malformed value decodes to no session, never an error. */
internal object LocateSessionCodec {
    private const val FIELD = '\u001F'

    fun encode(s: LocateSessionState?): String =
        if (s == null) "" else listOf(s.targetId, s.tab?.name ?: "", s.snapshotId?.toString() ?: "").joinToString(FIELD.toString())

    fun decode(raw: String?): LocateSessionState? {
        if (raw.isNullOrEmpty()) return null
        val f = raw.split(FIELD)
        if (f.size != 3 || f[0].isEmpty()) return null
        val tab = if (f[1].isEmpty()) null else runCatching { SnapshotTab.valueOf(f[1]) }.getOrNull() ?: return null
        val snapshot = if (f[2].isEmpty()) null else f[2].toLongOrNull() ?: return null
        return LocateSessionState(f[0], tab, snapshot)
    }
}
