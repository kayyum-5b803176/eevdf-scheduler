package com.eevdf.capabilities.taskwake

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a wake alert is posted with the app closed: banner and full-screen page, as an expired timer's. */
class WakeAlertPolicyTest {

    private fun decide(handover: Boolean, excluded: Boolean, overlay: Boolean) = WakeAlertPolicy.decide(handover, excluded, overlay)

    @Test fun `normally the banner shows and no full-screen page without the setting`() {
        val d = decide(handover = false, excluded = false, overlay = false)
        assertEquals(false, d.suppressBanner)
        assertEquals(false, d.attachFullScreenIntent)
    }

    @Test fun `the full-screen page follows the lock screen overlay setting`() {
        assertEquals(true, decide(false, false, overlay = true).attachFullScreenIntent)
        assertEquals(false, decide(false, false, overlay = false).attachFullScreenIntent)
    }

    @Test fun `an excluded app in front silences the banner only`() {
        val d = decide(handover = false, excluded = true, overlay = true)
        assertEquals(true, d.suppressBanner)
        assertEquals(true, d.attachFullScreenIntent)           // never affects the full-screen page, as for the timer
    }

    @Test fun `an excluded app in front without the overlay setting still has no full-screen page`() {
        val d = decide(handover = false, excluded = true, overlay = false)
        assertEquals(true, d.suppressBanner)
        assertEquals(false, d.attachFullScreenIntent)
    }

    @Test fun `a phone that stays silent for another phone has neither banner nor full-screen page`() {
        val d = decide(handover = true, excluded = false, overlay = true)
        assertEquals(true, d.suppressBanner)
        assertEquals(false, d.attachFullScreenIntent)
    }

    @Test fun `handover and an excluded app together change nothing more`() {
        val d = decide(handover = true, excluded = true, overlay = true)
        assertEquals(true, d.suppressBanner)
        assertEquals(false, d.attachFullScreenIntent)
    }

    @Test fun `every combination, the two outputs`() {
        for (handover in listOf(false, true)) for (excluded in listOf(false, true)) for (overlay in listOf(false, true)) {
            val d = decide(handover, excluded, overlay)
            assertEquals(handover || excluded, d.suppressBanner)
            assertEquals(!handover && overlay, d.attachFullScreenIntent)
        }
    }
}
