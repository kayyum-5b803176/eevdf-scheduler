package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskscheduling.LoadPlug
import com.eevdf.capabilities.taskscheduling.LoadRuns
import com.eevdf.capabilities.taskscheduling.LoadUse
import com.eevdf.capabilities.taskscheduling.SchedulerStart
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import com.eevdf.capabilities.taskscheduling.Effort
import com.eevdf.capabilities.taskstorage.TimelineBook.Totals
import com.eevdf.capabilities.runhistory.TimelineRun
import org.junit.Assert.assertEquals
import org.junit.Test

/** The real load box. */
private val box: (LoadRuns) -> LoadUse = CoreRouter(Supervisor(), BusLog()).let { SchedulerStart(it); it.port(Node("task-storage", "test.kt")).connect(LoadPlug.COUNT) }::ask

class TimelineBookTest {
    private fun press(n: Long, at: Long, action: String, task: String, limit: Long = 0) = Press("p:$n", "p", n, at, at, 1, action, task, limit, "p", 0)
    private fun rows(vararg p: Press, begin: Long = 0, parents: Map<String, String?> = mapOf("t" to "g", "g" to "top")) =
        TimelineBook.rows(Timeline.runs(p.toList(), 10_000_000), begin, emptyMap(), null, { TimelineBook.groups(it.taskId, null, null, parents) }, emptyMap(), { Effort(1.0, 1.0, 1.0) }, box)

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

    private fun loads(presses: List<Press>, known: List<TimelineRun> = emptyList(), effort: Double = 60.0) =
        TimelineBook.rows(Timeline.runs(presses, 100_000_000), 0, known.associateBy { it.id }, null, { emptyList() }, emptyMap(), { Effort.even(effort) }, box)

    @Test fun `a load stays when the sliders are moved, but not when an earlier run arrives late`() {
        val first = press(1, 1_000, "START", "t", 600_000); val second = press(3, 5_000_000, "START", "t", 600_000)
        val alone = loads(listOf(second))
        assertEquals(alone, loads(listOf(second), known = alone, effort = 90.0))
        assertEquals(loads(listOf(first, second)), loads(listOf(first, second), known = alone))
    }

    @Test fun `without the load box the time counts, known loads stay, and the rest is asked again`() {
        val first = press(1, 1_000, "START", "t", 600_000); val second = press(2, 5_000_000, "START", "t", 600_000)
        val dead = CoreRouter(Supervisor(), BusLog()).port(Node("task-storage", "test.kt")).connect(LoadPlug.COUNT)
        val known = loads(listOf(first))
        val broken = TimelineBook.rows(Timeline.runs(listOf(first, second), 100_000_000), 0, known.associateBy { it.id }, null, { emptyList() }, emptyMap(), { Effort.even(60.0) }, dead::ask)
        assertEquals(listOf(600L, 600L), broken.map { it.durationSecs })
        assertEquals(known.first(), broken.first())
        assertEquals(-1.0, broken.last().loadSnapshotCognitive, 0.0)
        assertEquals(loads(listOf(first, second)), loads(listOf(first, second), known = broken))
    }

    @Test fun `a load that no run can lead to is worked out again, and so is what follows it`() {
        val presses = listOf(press(1, 1_000, "START", "t", 600_000), press(2, 5_000_000, "START", "t", 600_000))
        val right = loads(presses)
        val wrong = right.map { it.copy(loadSnapshotCognitive = 50.0, loadSnapshotPhysical = 50.0, loadSnapshotEmotional = 50.0) }
        assertEquals(right, loads(presses, known = wrong))
    }
}
