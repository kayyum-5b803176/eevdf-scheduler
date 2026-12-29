package com.eevdf.capabilities.appforeground

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts

/**
 * Genuinely generic: "is any of this app's Activities currently started
 * (visible)?" — zero domain knowledge, no exceptions for any particular
 * screen. Any capability that needs a special-case adjustment (e.g.
 * alarm-ringer not wanting its own full-screen alarm overlay to count as
 * "the user is using the app") makes that adjustment locally, by combining
 * what `screen.changed` last said with its own signal — see alarm-ringer's
 * `AlarmOverlayTracker` for that pattern. This capability never grows a
 * second exception for a second caller; that would be the same mistake
 * repeated (see the redecomposition note in `notification`'s manifest.kt
 * for the same principle applied there).
 *
 * ALSO ANSWERS the `app.user.check` endpoint (v6.81.0): "is this Android user the one in the foreground?", asked by
 * alarm-ringer and task-wake when the "Foreground user" setting is on. Still generic — it knows nothing about alarms; the
 * callers decide what "not in front" means for them. A request topic is answered, not published, so it is not in the sets
 * below. Fallback if this capability is unavailable: no answer, which the callers read as "in front" — they ring.
 */
object AppForegroundManifest : CapabilityManifest {
    override val capabilityId = "app-foreground"
    override val shortName = "app"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()
    // 7.37.0: "is this Android user in front?" is a packet-network endpoint, and critical: it decides whether an alarm rings.
    override val serves: Set<Address> = setOf(
        Address("app-foreground", "user.check"),   // is this Android user the one in front?
    )
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.SCREEN_CHANGED)
    override val critical: Set<Address> = serves

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // `user.check` is critical, so it is answered even then. `screen.changed` is a report: whoever hears it keeps what was last said.
    }
}
