package com.eevdf.capabilities.callautoswitch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one rule for whether the hover bubble is on screen: call, switches, keyboard, own app, app list. */
class BubbleVisibilityTest {

    private val own = "com.eevdf.scheduler"

    private fun show(
        callActive: Boolean = true,
        bubbleEnabled: Boolean = true,
        calibrating: Boolean = false,
        imeVisible: Boolean = false,
        foreground: String? = "com.other.app",
        appList: Set<String> = emptySet(),
    ) = BubbleVisibility.shouldShow(callActive, bubbleEnabled, calibrating, imeVisible, foreground, own, appList)

    @Test fun shownDuringACallOnAnotherApp() = assertTrue(show())

    @Test fun hiddenWithoutACall() = assertFalse(show(callActive = false))

    @Test fun hiddenWhenTheBubbleIsSwitchedOff() = assertFalse(show(bubbleEnabled = false))

    @Test fun hiddenWhileCalibrating() = assertFalse(show(calibrating = true))

    @Test fun hiddenWhileTheKeyboardIsUp() = assertFalse(show(imeVisible = true))

    @Test fun hiddenWhileThisAppIsInFront() = assertFalse(show(foreground = own))

    @Test fun emptyListMeansEveryApp() = assertTrue(show(foreground = "com.any.app", appList = emptySet()))

    @Test fun emptyListStillShowsWhenTheAppInFrontIsUnknown() = assertTrue(show(foreground = null))

    @Test fun listedAppShows() = assertTrue(show(foreground = "com.maps", appList = setOf("com.maps", "com.mail")))

    @Test fun unlistedAppIsHidden() = assertFalse(show(foreground = "com.game", appList = setOf("com.maps")))

    @Test fun nonEmptyListHidesWhenTheAppInFrontIsUnknown() = assertFalse(show(foreground = null, appList = setOf("com.maps")))

    @Test fun thisAppIsHiddenEvenIfItIsOnTheList() =
        assertFalse(show(foreground = own, appList = setOf(own)))
}
