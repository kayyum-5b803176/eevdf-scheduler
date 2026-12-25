package com.eevdf.capabilities.taskstorage

import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineTest {

    private var number = 0L
    private fun press(place: String, at: Long, action: String, task: String, limit: Long = 0) =
        Press("$place:${++number}", place, number, at, at, 1, action, task, if (action == Press.START) limit else 0, place, 0)

    private fun text(runs: List<Timeline.Run>) = runs.joinToString(" ") { "${it.taskId}:${it.start}-${it.end ?: "now"}" }

    @Test fun `a start anywhere ends what ran before`() {
        val p = listOf(press("phone", 100, "START", "a", 9_000), press("tablet", 400, "START", "b", 9_000), press("tablet", 700, "STOP", "b"))
        val runs = Timeline.runs(p, 1_000)
        assertEquals("a:100-400 b:400-700", text(runs))
        assertEquals("tablet", runs[0].endedBy?.place)
    }

    @Test fun `a slice that ran out never counts past its end, also when the stop comes later`() {
        val p = listOf(press("phone", 100, "START", "a", 50), press("phone", 900, "STOP", "a"), press("phone", 950, "START", "a", 500))
        assertEquals("a:100-150 a:950-now", text(Timeline.runs(p, 1_000)))
    }

    @Test fun `a late stop of a task that is not running changes nothing`() {
        val p = listOf(press("phone", 100, "START", "a", 9_000), press("tablet", 200, "START", "b", 9_000), press("phone", 300, "STOP", "a"))
        assertEquals("a:100-200 b:200-now", text(Timeline.runs(p, 1_000)))
    }

    @Test fun `switching tasks in the same millisecond keeps the order of the presses`() {
        val p = listOf(press("phone", 100, "START", "a", 9_000), press("phone", 200, "STOP", "a"), press("phone", 200, "START", "a", 9_000))
        assertEquals("a:100-200 a:200-now", text(Timeline.runs(p, 1_000)))
    }

    @Test fun `every device gets the same runs in whatever order presses arrive, and no two overlap`() {
        val random = java.util.Random(7)
        val p = (1..400).map { press("p${random.nextInt(12)}", random.nextInt(100_000).toLong(), if (random.nextInt(3) == 0) "STOP" else "START", "t${random.nextInt(5)}", 1L + random.nextInt(900)) }
        val runs = Timeline.runs(p, 200_000)
        repeat(20) { assertEquals(runs, Timeline.runs(p.shuffled(random), 200_000)) }
        runs.zipWithNext().forEach { (a, b) -> assert(a.end!! <= b.start) }
    }

    @Test fun `differences names what the old history has wrong`() {
        val p = listOf(press("phone", 10_000, "START", "a", 60_000), press("tablet", 40_000, "START", "b", 60_000), press("tablet", 90_000, "STOP", "b"))
        val runs = Timeline.runs(p, 200_000)
        fun diff(vararg saved: Timeline.SavedRun) = Timeline.differences(saved.toList(), runs, 0, 200_000)
        assertEquals(emptyList<String>(), diff(Timeline.SavedRun("a", 10_005, 30), Timeline.SavedRun("b", 40_003, 49)))
        // The 26-hour day: the first phone credits its full slice although the tablet took over.
        assertEquals(listOf("different length: a at 10000, history 60 s, timeline 30 s"), diff(Timeline.SavedRun("a", 10_000, 60), Timeline.SavedRun("b", 40_000, 50)))
        assertEquals(2, diff(Timeline.SavedRun("b", 40_000, 50), Timeline.SavedRun("c", 95_000, 5)).size)
    }
}
