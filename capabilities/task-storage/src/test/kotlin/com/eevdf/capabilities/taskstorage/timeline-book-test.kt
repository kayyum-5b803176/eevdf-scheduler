package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskstorage.TimelineBook.Totals
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineBookTest {
    private fun press(n: Long, at: Long, action: String, task: String, limit: Long = 0) = Press("p:$n", "p", n, at, at, 1, action, task, limit, "p", 0)
    private fun rows(vararg p: Press, begin: Long = 0, parents: Map<String, String?> = mapOf("t" to "g", "g" to "top")) =
        TimelineBook.rows(Timeline.runs(p.toList(), 10_000_000), begin, emptyMap(), null, { TimelineBook.groups(it.taskId, null, null, parents) }, emptyMap()) { Triple(1.0, 1.0, 1.0) }

    @Test fun `a run counts once for the task and once for every group above it`() {
        val sums = TimelineBook.sums(rows(press(1, 1_000, "START", "t", 60_000), press(2, 11_900, "STOP", "t")))
        assertEquals(mapOf("t" to Totals(10, 1), "g" to Totals(10, 1), "top" to Totals(10, 1)), sums)
    }

    @Test fun `only runs that ended after the beginning count, and a running one does not count yet`() {
        val r = rows(press(1, 1_000, "START", "t", 5_000), press(2, 20_000, "START", "u", 9_000), press(3, 9_990_000, "START", "t", 60_000), begin = 10_000)
        assertEquals(listOf("u"), r.map { it.taskId })
    }

    @Test fun `totals start from the shared base, whatever stood there before`() {
        val now = mapOf("t" to Totals(10, 1))
        assertEquals(mapOf("t" to Totals(60, 6)), TimelineBook.all(mapOf("t" to Totals(999, 99)), mapOf("t" to Totals(50, 5)), emptyMap(), now))
        // A corrected run changes the total by the difference only.
        assertEquals(mapOf("t" to Totals(57, 6)), TimelineBook.changed(mapOf("t" to Totals(88, 6)), mapOf("t" to Totals(38, 1)), mapOf("t" to Totals(7, 1))))
    }

    @Test fun `a second placement leads to its own groups, and a loop in the tree ends`() {
        val parents = mapOf("t" to "g1", "g1" to null, "g2" to "top", "a" to "b", "b" to "a")
        assertEquals(listOf("g2", "top"), TimelineBook.groups("t", "t", "g2", parents))
        assertEquals(listOf("b"), TimelineBook.groups("a", null, null, parents))
    }

    @Test fun `weekdays match the calendar`() {
        for (day in 0L..400L) {
            val at = day * 86_400_000L + 5
            val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = at }
            assertEquals(c.get(java.util.Calendar.DAY_OF_WEEK), TimelineBook.weekDay(at))
        }
    }
}
