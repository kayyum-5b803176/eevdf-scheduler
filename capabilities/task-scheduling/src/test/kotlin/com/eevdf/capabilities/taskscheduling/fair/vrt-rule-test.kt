package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VrtRuleTest {

    private val begin = VrtMove(at = 100, shift = 5.0, weight = 4.0, begins = true)

    @Test fun `each run counts by the weight`() = assertEquals(5.0 + 60 / 4.0 + 20 / 4.0, VrtRule.now(listOf(RunEnd(200, 60), RunEnd(300, 20)), listOf(begin))!!, 1e-12)

    @Test fun `a run from before the beginning is in the first number already`() = assertEquals(5.0, VrtRule.now(listOf(RunEnd(100, 60)), listOf(begin))!!, 0.0)

    @Test fun `a place without a beginning has no VRT`() = assertNull(VrtRule.now(listOf(RunEnd(200, 60)), listOf(VrtMove(150, 1.0, 4.0))))

    @Test fun `another weight counts from then on only`() =
        assertEquals(5.0 + 60 / 4.0 + 60 / 8.0, VrtRule.now(listOf(RunEnd(200, 60), RunEnd(300, 60)), listOf(begin, VrtMove(250, 0.0, 8.0)))!!, 1e-12)

    @Test fun `a late run counts, whatever came after it`() {
        val moves = listOf(begin, VrtMove(250, -3.0, 4.0))
        val without = VrtRule.now(listOf(RunEnd(300, 20)), moves)!!
        assertEquals(without + 60 / 4.0, VrtRule.now(listOf(RunEnd(300, 20), RunEnd(200, 60)), moves)!!, 1e-12)
    }

    @Test fun `the order of arrival does not matter, to the last digit`() {
        val runs = (1..40).map { RunEnd(100L + it * 7, it * 3L) }
        val moves = listOf(begin) + (1..9).map { VrtMove(100L + it * 31, 0.1 * it, 1.0 + it) }
        val right = VrtRule.now(runs, moves)
        repeat(20) { assertEquals(right, VrtRule.now(runs.shuffled(), moves.shuffled())) }
    }

    @Test fun `no weight, no time`() = assertEquals(5.0, VrtRule.now(listOf(RunEnd(200, 60)), listOf(begin.copy(weight = 0.0)))!!, 0.0)
}
