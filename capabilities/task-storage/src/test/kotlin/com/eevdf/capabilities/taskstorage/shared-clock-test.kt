package com.eevdf.capabilities.taskstorage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedClockTest {
    private val homes = mapOf("phone0" to "Phone", "phone10" to "Phone", "pad0" to "Pad", "third0" to "Third")
    private fun press(place: String, elapsed: Long, at: Long, boot: Long = 1) = Press("$place:$elapsed", place, 1, at, elapsed, boot, Press.START, "t", 0, place, 0)
    private fun tick(p: Press) = SharedClock.Tick(p.place, p.boot, p.elapsed, p.at)
    private fun clock(matches: List<ClockMatch>, vararg p: Press) = SharedClock(homes, matches, p.map(::tick), "Phone")

    @Test fun `a device that is four seconds behind is put right, and so is every profile on it`() {
        val c = clock(listOf(ClockMatch("m", "Pad", 1, 500, 996_500, "Phone", 1, 100, 1_000_500, 30)))
        assertEquals(1_010_000L, c.of(press("pad0", 10_000, 1_006_000)))
        assertEquals(1_010_000L, c.of(press("phone10", 9_600, 1_010_000)))
        assertEquals(4_000L, c.reach)
    }

    @Test fun `clocks closer than a second are the same clock`() {
        val p = press("pad0", 10_000, 1_006_000)
        val c = clock(listOf(ClockMatch("m", "Pad", 1, 500, 996_500, "Phone", 1, 100, 997_300, 30)), p)
        assertEquals(p.at, c.of(p)); assertEquals(0L, c.reach)
    }

    @Test fun `a device that only met another one is matched through it, and one that met nobody keeps its time`() {
        val c = clock(listOf(
            ClockMatch("1", "Pad", 1, 0, 996_000, "Phone", 1, 0, 1_000_000, 30), ClockMatch("2", "Pad", 1, 0, 996_000, "Third", 1, 0, 1_056_000, 30),
        ))
        assertEquals(1_000_500L, c.of(press("third0", 500, 1_056_500)))
        assertEquals(77L, c.of(press("lonely", 5, 77)))
    }

    @Test fun `an hour set by hand and put right again does not move the presses`() {
        val hour = 3_600_000L
        val all = listOf(press("phone0", 1_000, 1_001_000), press("phone0", 2_000, 1_002_000), press("phone0", 3_000, 1_003_000 + hour), press("phone0", 4_000, 1_004_000))
        val c = clock(emptyList(), *all.toTypedArray())
        assertEquals(listOf(1_001_000L, 1_002_000L, 1_003_000L, 1_004_000L), all.map { c.of(it) })
    }

    @Test fun `a press that shows a clock set by hand is noticed, slow drift is not`() {
        val c = clock(emptyList(), press("phone0", 1_000, 1_001_000))
        val day = 86_400_000L
        assertTrue(c.learn(press("phone0", 1_000 + day, 1_001_000 + day + 1_700)))
        assertFalse(c.learn(press("phone0", 2_000 + day, 1_002_000 + day + 60_000)))
    }
}
