package com.eevdf.capabilities.taskscheduling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderRuleTest {

    private class E(val id: String, val s: Standing)

    private fun fair(id: String, vruntime: Double, slice: Long = 60, weight: Double = 4.0, tier: Tier = Tier.FAIR) = E(id, Standing(tier, 0.0, vruntime, weight, slice))
    private fun top(id: String, tier: Tier, urgency: Double) = E(id, Standing(tier, urgency, 0.0, 4.0, 60))
    private fun order(vararg e: E) = OrderRule.order(e.toList()) { it.s }.map { it.id }

    @Test fun `nothing gives nothing`() = assertEquals(emptyList<String>(), order())

    @Test fun `deadline, realtime, fair, over quota`() =
        assertEquals(listOf("d", "r", "f", "q"), order(fair("q", 0.0, tier = Tier.OVER_QUOTA), fair("f", 900.0), top("r", Tier.REALTIME, -10.0), top("d", Tier.DEADLINE, 700.0)))

    @Test fun `the soonest deadline and the highest realtime priority first`() =
        assertEquals(listOf("d1", "d2", "r90", "r20"), order(top("r20", Tier.REALTIME, -20.0), top("d2", Tier.DEADLINE, 500.0), top("r90", Tier.REALTIME, -90.0), top("d1", Tier.DEADLINE, 30.0)))

    @Test fun `a short slice does not help who is already ahead`() = assertEquals(listOf("write", "read"), order(fair("read", 100.0, slice = 60), fair("write", 20.0, slice = 1200)))

    @Test fun `with equal run time the shorter slice is first`() = assertEquals(listOf("short", "long"), order(fair("long", 50.0, slice = 1200), fair("short", 50.0, slice = 60)))

    @Test fun `equal in fractions is not ahead`() {
        val third = 0.1 + 0.2
        assertEquals(listOf("a", "b", "c"), order(fair("c", third, slice = 90), fair("a", third, slice = 30), fair("b", third, slice = 60)))
    }

    @Test fun `what is over its quota does not count in the average of the others`() =
        assertEquals(listOf("a", "b", "q"), order(fair("b", 20.0, slice = 60), fair("a", 10.0, slice = 60), fair("q", 90_000.0, tier = Tier.OVER_QUOTA)))

    /** The definition of EEVDF, written once more on its own: 3,000 random lists. */
    @Test fun `it is EEVDF`() {
        val random = java.util.Random(9)
        repeat(3000) {
            val list = (0 until 2 + random.nextInt(9)).map { fair("t$it", random.nextInt(900) / 7.0, 60L * (1 + random.nextInt(40)), 1.0 + random.nextInt(7)) }
            val average = list.sumOf { it.s.vruntime * it.s.weight } / list.sumOf { it.s.weight }
            val got = OrderRule.order(list) { it.s }
            assertEquals(list.toSet(), got.toSet())
            val due = got.takeWhile { it.s.vruntime <= average + 1e-6 }; val ahead = got.drop(due.size)
            assertTrue(ahead.all { it.s.vruntime > average })
            assertTrue(due.zipWithNext().all { (x, y) -> x.s.vruntime + x.s.sliceSeconds / x.s.weight <= y.s.vruntime + y.s.sliceSeconds / y.s.weight })
            assertTrue(ahead.zipWithNext().all { (x, y) -> x.s.vruntime <= y.s.vruntime })
        }
    }
}
