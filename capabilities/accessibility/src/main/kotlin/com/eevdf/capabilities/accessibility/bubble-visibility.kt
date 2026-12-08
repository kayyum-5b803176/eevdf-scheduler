package com.eevdf.capabilities.accessibility

/**
 * The one rule for "should the hover bubble be on screen right now" — pure, so it is unit-tested on the JVM.
 *
 * `wanted` is the call logic's wish (a call is on and the bubble is switched on, from `accessibility.bubble-wanted`).
 * The bubble is on screen only while ALL of these hold:
 *  - it is wanted and the calibration screen is not open;
 *  - the keyboard is not showing;
 *  - the app in front is not this app (it has its own timer card);
 *  - the app list allows it: an empty list means every app, otherwise the app in front must be on the list.
 *
 * When the app in front cannot be determined, an empty list still shows the bubble (there is nothing to filter
 * on) and a non-empty list hides it (it cannot be confirmed that the app is on the list).
 */
internal object BubbleVisibility {

    fun shouldShow(
        wanted: Boolean,
        calibrating: Boolean,
        imeVisible: Boolean,
        foregroundPackage: String?,
        ownPackage: String,
        appList: Set<String>,
    ): Boolean {
        if (!wanted || calibrating || imeVisible) return false
        if (foregroundPackage == ownPackage) return false
        if (appList.isEmpty()) return true
        return foregroundPackage != null && foregroundPackage in appList
    }
}
