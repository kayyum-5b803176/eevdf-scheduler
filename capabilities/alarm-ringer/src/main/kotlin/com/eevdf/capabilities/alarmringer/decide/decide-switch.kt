package com.eevdf.capabilities.alarmringer

import android.content.Context

/**
 * The switch of the `decide/` folder (7.41.0): the ONLY file of this folder that another folder of alarm-ringer may use. The pure
 * ring decision and the foreground-app read stay behind it. Nothing here goes over the network.
 */
internal object DecideSwitch {

    /** The package in front, or null (no usage access, nothing found). */
    fun foregroundPackage(context: Context): String? = ForegroundAppDetector.getForegroundPackage(context)

    /** How a timer expiry should present itself: banner suppressed, full-screen attached. */
    fun decide(appForeground: Boolean, excludeAppMatch: Boolean, lockScreenOverlayEnabled: Boolean) =
        AlarmNotificationPolicy.decide(appForeground, excludeAppMatch, lockScreenOverlayEnabled)
}
