package com.eevdf.capabilities.tasklistscreen.screensnapshot

import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab.QUEUE
import com.eevdf.capabilities.tasklistscreen.screensnapshot.SnapshotTab.SCHEDULE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The screen snapshot's memory: last 8 different states, duplicates discarded. */
class SnapshotHistoryTest {

    /** A state that differs from every other [state] with a different [n] (its own group id makes it unique). */
    private fun state(n: Int) = mapOf("g1" to (n % 2 == 0), "g2" to (n / 2 % 2 == 0), "only$n" to true)

    @Test fun `a different state is kept`() {
        val h = SnapshotHistory()
        h.add(QUEUE, mapOf("a" to true), 1_000L)
        h.add(QUEUE, mapOf("a" to false), 1_001L)
        assertEquals(2, h.all().size)
    }

    @Test fun `the same state is discarded and the one already held is returned`() {
        val h = SnapshotHistory()
        val first = h.add(QUEUE, mapOf("a" to true, "b" to false), 1_000L)
        val again = h.add(QUEUE, mapOf("a" to true, "b" to false), 2_000L)
        assertEquals(first, again)
        assertEquals(1, h.all().size)
    }

    @Test fun `the order the groups were listed in does not make a state different`() {
        val h = SnapshotHistory()
        val first = h.add(QUEUE, linkedMapOf("a" to true, "b" to false), 1_000L)
        val again = h.add(QUEUE, linkedMapOf("b" to false, "a" to true), 2_000L)
        assertEquals(first, again)
        assertEquals(1, h.all().size)
    }

    @Test fun `the same groups on the other tab are a different state`() {
        val h = SnapshotHistory()
        val q = h.add(QUEUE, mapOf("a" to true), 1_000L)
        val s = h.add(SCHEDULE, mapOf("a" to true), 2_000L)
        assertFalse(q == s)
        assertEquals(2, h.all().size)
    }

    @Test fun `a repeat is found anywhere in what is held, not only the newest`() {
        val h = SnapshotHistory()
        val a = h.add(QUEUE, mapOf("x" to true), 1_000L)
        h.add(QUEUE, mapOf("x" to false), 2_000L)
        assertEquals(a, h.add(QUEUE, mapOf("x" to true), 3_000L))
        assertEquals(2, h.all().size)
    }

    @Test fun `only the last 8 different states are kept`() {
        val h = SnapshotHistory()
        val ids = (1..9).map { h.add(QUEUE, state(it), 1_000L + it) }
        assertEquals(8, h.all().size)
        assertNull(h.get(ids.first()))                 // the oldest was dropped
        assertTrue(h.get(ids.last()) != null)
        assertEquals(ids.drop(1), h.all().map { it.id })
    }

    @Test fun `a state that was dropped can be stored again`() {
        val h = SnapshotHistory()
        val oldest = h.add(QUEUE, state(1), 1_000L)
        (2..9).forEach { h.add(QUEUE, state(it), 1_000L + it) }
        assertNull(h.get(oldest))
        val back = h.add(QUEUE, state(1), 5_000L)
        assertTrue(back != oldest)
        assertEquals(8, h.all().size)
    }

    @Test fun `ids grow even when the clock does not`() {
        val h = SnapshotHistory()
        val a = h.add(QUEUE, state(1), 1_000L)
        val b = h.add(QUEUE, state(2), 1_000L)
        val c = h.add(QUEUE, state(3), 500L)
        assertTrue(a < b && b < c)
    }

    @Test fun `remove returns the snapshot and forgets it`() {
        val h = SnapshotHistory()
        val id = h.add(SCHEDULE, mapOf("a" to false), 1_000L)
        val got = h.remove(id)
        assertEquals(mapOf("a" to false), got?.groups)
        assertEquals(SCHEDULE, got?.tab)
        assertNull(h.get(id))
        assertNull(h.remove(id))
    }

    @Test fun `removing one leaves the others`() {
        val h = SnapshotHistory()
        val a = h.add(QUEUE, state(1), 1_000L)
        val b = h.add(QUEUE, state(2), 1_001L)
        h.remove(a)
        assertEquals(listOf(b), h.all().map { it.id })
    }

    @Test fun `latest is the newest of that tab`() {
        val h = SnapshotHistory()
        h.add(QUEUE, state(1), 1_000L)
        val q2 = h.add(QUEUE, state(2), 1_001L)
        val s1 = h.add(SCHEDULE, state(3), 1_002L)
        assertEquals(q2, h.latest(QUEUE)?.id)
        assertEquals(s1, h.latest(SCHEDULE)?.id)
        assertNull(SnapshotHistory().latest(QUEUE))
    }

    @Test fun `a restored history longer than the limit keeps the newest`() {
        val held = (1..12).map { GroupStateSnapshot(it.toLong(), QUEUE, state(it)) }
        val h = SnapshotHistory(initial = held)
        assertEquals((5L..12L).toList(), h.all().map { it.id })
    }

    @Test fun `a captured map is copied, so changing the original later changes nothing`() {
        val h = SnapshotHistory()
        val source = linkedMapOf("a" to true)
        val id = h.add(QUEUE, source, 1_000L)
        source["a"] = false
        assertEquals(mapOf("a" to true), h.get(id)?.groups)
    }
}
