package com.eevdf.capabilities.accessibility

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * `accessibility` owns the app's one accessibility service, the way `notification` owns notifications (6.83.0).
 *
 * It does the Android work — the service, the bubble window and its drag / snap / rotation, the keyboard and app-in-front
 * checks, "is the service on" — and knows nothing about calls, tasks or timers. Other capabilities send it plain data:
 *
 *   • `accessibility.bubble-wanted` (retained): what the hover bubble should be now (shown or not, green or blue dot) — published by call-autoswitch only on
 *     a change. Retained because Android connects the service on its own schedule, possibly after the publish.
 *   • `accessibility.bubble-tapped` / `accessibility.bubble-visible-changed`: what comes back. Nothing high-frequency
 *     (drag, keyboard, foreground app) ever travels on the bus.
 *   • `accessibility.status-requested`: is the service switched on in Android's settings.
 *
 * Why one service for the whole app: Android shows one Accessibility line per service. Another feature that needs the
 * accessibility API adds its request / event topics here and its mechanics to this capability; it never declares a second
 * service. The service's config is the union of what features need, so a feature that asks for more raises it for all.
 *
 * Restoring alarms after a restart needs no code here: Android starts an enabled accessibility service by itself at boot,
 * which creates the app process, and `boot-receiver` restores on every process start.
 */
object AccessibilityManifest : CapabilityManifest {
    override val capabilityId = "accessibility"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.ACCESSIBILITY_BUBBLE_TAPPED,
        Topics.ACCESSIBILITY_BUBBLE_VISIBLE_CHANGED,
        // (it also ANSWERS accessibility.status-requested, a request topic)
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.ACCESSIBILITY_BUBBLE_WANTED,
    )
    override val answers: Set<RequestTopic<*, *>> = setOf(
        Topics.ACCESSIBILITY_STATUS_REQUESTED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable, no floating bubble appears; the service itself is the system's, not ours, so it keeps getting
        // started at boot and the alarm restore still happens. Nothing else degrades.
    }
}
