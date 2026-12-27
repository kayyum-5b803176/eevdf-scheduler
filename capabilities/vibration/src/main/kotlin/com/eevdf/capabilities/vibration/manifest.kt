package com.eevdf.capabilities.vibration

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts

/**
 * Fully isolated: zero dependency on `sound`, `alarm-ringer`,
 * `task-list-screen`, or `settings-screens`. Every trigger arrives as a
 * topic (see [subscribes]) and every real action it takes is itself
 * published as a topic (see [publishes]) — nothing here is reached by a
 * direct import from anywhere, and this capability never imports anything
 * outside `kernel` and `settings-storage` (for the pure prefs-key constants
 * and pattern list it shares with settings-screens — see
 * `VibrationPrefs`'s own KDoc for why that's data-sharing, not a behavior
 * dependency).
 */
object VibrationManifest : CapabilityManifest {
    override val capabilityId = "vibration"
    override val shortName = "vibration"
    override val publishes: Set<Topic<*>> = setOf(Topics.VIBRATION_STARTED, Topics.VIBRATION_STOPPED)
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.VIBRATION_PREVIEW_REQUESTED,
        Topics.WAKE_ALERT_REQUESTED,
        Topics.WAKE_ALERT_STOP_REQUESTED,
    )

    // Hears that the timer alarm rings or was stopped (bus v2 since 7.80.6).
    override val serves: Set<Address> = setOf(Address("vibration", "alarm.changed"))
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.ALARM_CHANGED)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: no alarm vibration, no pattern preview plays. The
        // visual alarm and sound are both independent of this capability —
        // neither depends on vibration also being available.
    }
}
