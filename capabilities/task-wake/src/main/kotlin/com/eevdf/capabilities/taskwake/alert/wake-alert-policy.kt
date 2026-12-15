package com.eevdf.capabilities.taskwake

/**
 * Pure decision: how is a wake alert posted while the app is closed? Same two styles as an expired timer
 * (`AlarmNotificationPolicy`), minus the app-on-screen input — this only runs when the app is not on screen.
 *
 *  • the BANNER (the heads-up peek) is suppressed when another phone rings instead (multi-device Handover) or when an app
 *    on the Exclude App list is in front, so the alert does not pop over a video or the camera;
 *  • the FULL-SCREEN page is attached when the Lock Screen Overlay setting is on, except on a phone that stays silent.
 *    An excluded app in front never affects it: it only ever applies to the banner, as for the timer.
 *
 * The wake profile's sound and vibration are not decided here: they ring unless another phone is the one in use.
 */
internal object WakeAlertPolicy {

    data class Decision(
        /** True → post the notification silently (no heads-up peek). */
        val suppressBanner: Boolean,
        /** True → attach the full-screen page to the notification. */
        val attachFullScreenIntent: Boolean,
    )

    fun decide(silentHandover: Boolean, excludedAppInFront: Boolean, lockScreenOverlayEnabled: Boolean): Decision = Decision(
        suppressBanner = silentHandover || excludedAppInFront,
        attachFullScreenIntent = !silentHandover && lockScreenOverlayEnabled,
    )
}
