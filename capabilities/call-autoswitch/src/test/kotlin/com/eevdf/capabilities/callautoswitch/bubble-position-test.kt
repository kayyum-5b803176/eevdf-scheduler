package com.eevdf.capabilities.callautoswitch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hover bubble's placement arithmetic: centre fractions ↔ window top-left, clamping, defaults, orientation. */
class BubblePositionTest {

    // A 1000 × 2000 portrait screen and a 100 px bubble keep the numbers easy to read.
    private val w = 1000
    private val h = 2000
    private val size = 100

    @Test
    fun orientation_isLandscapeOnlyWhenWiderThanTall() {
        assertTrue(BubblePosition.isLandscape(2000, 1000))
        assertFalse(BubblePosition.isLandscape(1000, 2000))
        assertFalse(BubblePosition.isLandscape(1000, 1000))
    }

    @Test
    fun centreFraction_becomesTheTopLeftHalfABubbleBack() {
        val p = BubblePosition.topLeftFromFraction(0.5f, 0.5f, w, h, size)
        assertEquals(BubblePosition.Point(450, 950), p)
    }

    @Test
    fun fractionsAtTheEdges_areClampedSoTheWholeBubbleStaysOnScreen() {
        assertEquals(BubblePosition.Point(0, 0), BubblePosition.topLeftFromFraction(0f, 0f, w, h, size))
        assertEquals(BubblePosition.Point(900, 1900), BubblePosition.topLeftFromFraction(1f, 1f, w, h, size))
    }

    @Test
    fun clamp_pullsAnOutOfRangePositionBackOnScreen() {
        assertEquals(BubblePosition.Point(0, 0), BubblePosition.clamp(-50, -1, w, h, size))
        assertEquals(BubblePosition.Point(900, 1900), BubblePosition.clamp(5000, 5000, w, h, size))
    }

    @Test
    fun clamp_onAScreenSmallerThanTheBubble_sitsAtZeroInsteadOfCrashing() {
        assertEquals(BubblePosition.Point(0, 0), BubblePosition.clamp(40, 40, 80, 60, size))
    }

    @Test
    fun saveThenRestore_returnsTheSamePosition() {
        val saved = BubblePosition.fractionFromTopLeft(300, 700, w, h, size)
        val back = BubblePosition.topLeftFromFraction(saved.first, saved.second, w, h, size)
        // Rounding may move it by at most a pixel; it must not drift further.
        assertTrue(kotlin.math.abs(back.x - 300) <= 1)
        assertTrue(kotlin.math.abs(back.y - 700) <= 1)
    }

    @Test
    fun theSameFractionLandsInTheRightPlaceInEachOrientation() {
        // Portrait 1000 × 2000 and landscape 2000 × 1000 hold different positions; each is applied to its own screen.
        assertEquals(BubblePosition.Point(450, 950), BubblePosition.topLeftFromFraction(0.5f, 0.5f, 1000, 2000, size))
        assertEquals(BubblePosition.Point(950, 450), BubblePosition.topLeftFromFraction(0.5f, 0.5f, 2000, 1000, size))
    }

    @Test
    fun fractionFromAPoint_isClampedToTheScreen() {
        assertEquals(Pair(0f, 1f), BubblePosition.fractionFromPoint(-5f, 3000f, w, h))
        assertEquals(Pair(0.25f, 0.5f), BubblePosition.fractionFromPoint(250f, 1000f, w, h))
    }

    @Test
    fun anUnsetOrientation_defaultsToTheRightEdgeVerticallyCentred() {
        val p = BubblePosition.defaultTopLeft(1080, 2400, size, 8)
        assertEquals(BubblePosition.Point(1080 - 100 - 8, (2400 - 100) / 2), p)
    }

    @Test
    fun aZeroSizedScreen_doesNotDivideByZero() {
        assertEquals(Pair(0f, 0f), BubblePosition.fractionFromTopLeft(10, 10, 0, 0, size))
        assertEquals(Pair(0f, 0f), BubblePosition.fractionFromPoint(10f, 10f, 0, 0))
    }
}
