package com.eevdf.capabilities.statsscreens

import com.eevdf.capabilities.runhistory.RunDailySummary
import com.eevdf.capabilities.runhistory.RunLogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drill down of the statistics cards: what a group adds up to, and the way back and forward. */
class StatsTreeTest {

    // work { projectA { coding, review }, emails }, cooking
    private val nodes = listOf(
        StatsNode("work", null, true), StatsNode("projectA", "work", true),
        StatsNode("coding", "projectA", false), StatsNode("review", "projectA", false),
        StatsNode("emails", "work", false), StatsNode("cooking", null, false),
    )
    private val tree = StatsTree(nodes, grouped = true)

    private fun run(task: String, secs: Long, prev: String? = null) = RunLogEntry(taskId = task, startEpoch = 0L, durationSecs = secs, prevTaskId = prev)

    private fun total(entries: List<RunLogEntry>) = entries.groupBy { it.taskId }.mapValues { (_, e) -> e.sumOf { it.durationSecs } }

    @Test fun `each level adds up to the row that opened it`() {
        val runs = listOf(run("coding", 7), run("review", 3), run("emails", 5), run("cooking", 4))
        assertEquals(mapOf("work" to 15L, "cooking" to 4L), total(tree.runs(runs, null)))
        assertEquals(mapOf("projectA" to 10L, "emails" to 5L), total(tree.runs(runs, "work")))
        assertEquals(mapOf("coding" to 7L, "review" to 3L), total(tree.runs(runs, "projectA")))
    }

    @Test fun `with groups off every task is its own row`() {
        val runs = listOf(run("coding", 7), run("gone", 2))
        val flat = StatsTree(nodes, grouped = false)
        assertEquals(runs, flat.runs(runs, null))
        assertFalse(flat.opens("work"))
    }

    @Test fun `one day of a group is one day`() {
        fun day(task: String, day: Long, secs: Long) = RunDailySummary(taskId = task, dayEpoch = day, totalSecs = secs, runCount = 1)
        val days = tree.days(listOf(day("coding", 1, 7), day("review", 1, 3), day("coding", 2, 1)), "work")
        assertEquals(listOf(1L to 10L, 2L to 1L), days.map { it.dayEpoch to it.totalSecs })
        assertEquals(2, days.first().runCount)
    }

    @Test fun `a switch inside a group is no switch one level up`() {
        val inside = tree.runs(listOf(run("review", 3, prev = "coding")), "work").single()
        assertEquals(inside.taskId, inside.prevTaskId)
        assertNull(tree.runs(listOf(run("emails", 3, prev = "cooking")), "work").single().prevTaskId)
    }

    @Test fun `damaged parents never lose a task`() {
        val odd = StatsTree(listOf(StatsNode("a", "b", true), StatsNode("b", "a", true), StatsNode("t", "missing", false)), grouped = true)
        assertEquals("a", odd.rowOf("a", null))
        assertEquals("t", odd.rowOf("t", null))
        assertEquals("deleted", odd.rowOf("deleted", null))
        assertNull(odd.rowOf("deleted", "a"))
    }

    @Test fun `back and forward like a browser`() {
        val steps = StatsSteps()
        assertFalse(steps.canBack || steps.canForward)
        steps.open("work"); steps.open("projectA")
        steps.back()
        assertEquals("work", steps.level)
        steps.back()
        assertNull(steps.level)
        steps.forward(); steps.forward()
        assertEquals("projectA", steps.level)
        steps.back(); steps.open("other")
        assertFalse(steps.canForward)
        assertTrue(steps.canBack)
    }

    @Test fun `the window reads time and refuses anything else`() {
        assertEquals(7 * 86_400L, parseStatsWindow("7d"))
        assertEquals(86_400L + 12 * 3_600L, parseStatsWindow(" 1D 12h "))
        assertEquals(1_800L, parseStatsWindow("30 min"))
        assertEquals(90L, parseStatsWindow("90"))
        assertEquals(365 * 86_400L, parseStatsWindow("9999d"))
        for (bad in listOf("abc", "", "0", "0d", "d", "-5")) assertNull(bad, parseStatsWindow(bad))
    }
}
