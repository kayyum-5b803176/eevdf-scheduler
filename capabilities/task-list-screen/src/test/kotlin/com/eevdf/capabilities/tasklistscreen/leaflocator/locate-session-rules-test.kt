package com.eevdf.capabilities.tasklistscreen.leaflocator

import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab.QUEUE
import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab.SCHEDULE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When a located preempt ends, what a tab switch asks of it, and how it is saved. */
class LocateSessionRulesTest {

    private val parents = mapOf("report-a" to "reports", "report-b" to "reports", "reports" to "work", "work" to null, "other" to null)
    private val parentOf: (String) -> String? = { parents[it] }

    private fun session(tab: com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab? = QUEUE, snapshot: Long? = 7L) = LocateSessionState("reports", tab, snapshot)

    // ── Tabs ──────────────────────────────────────────────────────────────────

    @Test fun `only Queue and Schedule have cards`() {
        assertEquals(QUEUE, LocateSessionRules.tabOfIndex(0))
        assertEquals(SCHEDULE, LocateSessionRules.tabOfIndex(1))
        assertNull(LocateSessionRules.tabOfIndex(2))
        assertNull(LocateSessionRules.tabOfIndex(-1))
    }

    // ── When it ends ──────────────────────────────────────────────────────────

    @Test fun `it goes on while the current task is the woken group or inside it`() {
        assertEquals(false, LocateSessionRules.isOver(session(), "reports", parentOf))
        assertEquals(false, LocateSessionRules.isOver(session(), "report-a", parentOf))
    }

    @Test fun `the swap to another leaf of the same group does not end it`() {
        // on Schedule report-b was selected; after the tab switch Queue selects report-a
        assertEquals(false, LocateSessionRules.isOver(session(SCHEDULE), "report-a", parentOf))
    }

    @Test fun `it ends when the card is closed`() {
        assertEquals(true, LocateSessionRules.isOver(session(), null, parentOf))
    }

    @Test fun `it ends when another task is picked`() {
        assertEquals(true, LocateSessionRules.isOver(session(), "other", parentOf))
    }

    @Test fun `a woken leaf ends it as soon as it is not current`() {
        val leafSession = LocateSessionState("report-a", QUEUE, 7L)
        assertEquals(false, LocateSessionRules.isOver(leafSession, "report-a", parentOf))
        assertEquals(true, LocateSessionRules.isOver(leafSession, "report-b", parentOf))
    }

    // ── A tab switch ──────────────────────────────────────────────────────────

    @Test fun `switching to the other of Queue and Schedule restores and locates again`() {
        assertEquals(TabChange.RestoreThenLocate(QUEUE), LocateSessionRules.onTabChange(session(SCHEDULE), QUEUE))
        assertEquals(TabChange.RestoreThenLocate(SCHEDULE), LocateSessionRules.onTabChange(session(QUEUE), SCHEDULE))
    }

    @Test fun `switching to a tab with no cards only restores`() {
        assertEquals(TabChange.RestoreOnly, LocateSessionRules.onTabChange(session(SCHEDULE), null))
    }

    @Test fun `with nothing held, switching to a tab with no cards does nothing`() {
        assertEquals(TabChange.NoChange, LocateSessionRules.onTabChange(session(tab = null, snapshot = null), null))
    }

    @Test fun `coming back from a tab with no cards locates again`() {
        assertEquals(TabChange.RestoreThenLocate(QUEUE), LocateSessionRules.onTabChange(session(tab = null, snapshot = null), QUEUE))
    }

    @Test fun `the tab that is already open is left alone`() {
        assertEquals(TabChange.NoChange, LocateSessionRules.onTabChange(session(QUEUE), QUEUE))
    }

    @Test fun `a session with no leaf found on the tab tries again on the next switch`() {
        assertEquals(TabChange.RestoreThenLocate(SCHEDULE), LocateSessionRules.onTabChange(session(tab = null, snapshot = null), SCHEDULE))
    }

    // ── Saved form ────────────────────────────────────────────────────────────

    @Test fun `a session survives encode and decode`() {
        val s = LocateSessionState("group-1", SCHEDULE, 123L)
        assertEquals(s, LocateSessionCodec.decode(LocateSessionCodec.encode(s)))
    }

    @Test fun `a session with no tab and no snapshot survives`() {
        val s = LocateSessionState("group-1", null, null)
        assertEquals(s, LocateSessionCodec.decode(LocateSessionCodec.encode(s)))
    }

    @Test fun `no session is saved as nothing and read back as nothing`() {
        assertEquals("", LocateSessionCodec.encode(null))
        assertNull(LocateSessionCodec.decode(""))
        assertNull(LocateSessionCodec.decode(null))
    }

    @Test fun `a malformed value is no session`() {
        assertNull(LocateSessionCodec.decode("garbage"))
        assertNull(LocateSessionCodec.decode("g\u001FNO_TAB\u001F1"))
        assertNull(LocateSessionCodec.decode("g\u001FQUEUE\u001Fnot-a-number"))
        assertNull(LocateSessionCodec.decode("\u001FQUEUE\u001F1"))
    }
}
