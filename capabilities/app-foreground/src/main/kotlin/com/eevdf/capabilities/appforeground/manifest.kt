package com.eevdf.capabilities.appforeground

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * Genuinely generic: "is any of this app's Activities currently started
 * (visible)?" — zero domain knowledge, no exceptions for any particular
 * screen. Any capability that needs a special-case adjustment (e.g.
 * alarm-ringer not wanting its own full-screen alarm overlay to count as
 * "the user is using the app") makes that adjustment locally, by combining
 * this topic's retained value with its own signal — see alarm-ringer's
 * `AlarmOverlayTracker` for that pattern. This capability never grows a
 * second exception for a second caller; that would be the same mistake
 * repeated (see the redecomposition note in `notification`'s manifest.kt
 * for the same principle applied there).
 *
 * ALSO ANSWERS the `app-foreground/user.check` endpoint (v6.81.0): "is this Android user the one in the foreground?", asked by
 * alarm-ringer and task-wake when the "Foreground user" setting is on. Still generic — it knows nothing about alarms; the
 * callers decide what "not in front" means for them. A request topic is answered, not published, so it is not in the sets
 * below. Fallback if this capability is unavailable: no answer, which the callers read as "in front" — they ring.
 */
object AppForegroundManifest : CapabilityManifest {
    override val capabilityId = "app-foreground"
    override val shortName = "app"
    override val publishes: Set<Topic<*>> = setOf(Topics.APP_FOREGROUND_CHANGED)
    override val subscribes: Set<Topic<*>> = emptySet()
    // 7.37.0: "is this Android user in front?" is a packet-network endpoint, and critical: it decides whether an alarm rings.
    override val serves: Set<Address> = setOf(Address("app-foreground", "user.check"))
    override val critical: Set<Address> = serves

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable, Topics.APP_FOREGROUND_CHANGED simply never updates
        // again — readers keep getting the last value it retained (or null,
        // pre-first-publish). Since "no activity has started yet" and
        // "tracker unavailable" both correctly degrade to treating the app
        // as not foreground, this has no separate fallback behavior to define.
    }
}
