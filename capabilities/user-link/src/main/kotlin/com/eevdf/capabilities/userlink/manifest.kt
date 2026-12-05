package com.eevdf.capabilities.userlink

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * Cross-user cards: carries an expired-alarm card between the Android users of one phone, and the Stop back.
 * Reaches no other capability directly: everything it hears and says is a topic, and it draws nothing itself
 * (`timer-card` draws the card it publishes).
 */
object UserLinkManifest : CapabilityManifest {
    override val capabilityId = "user-link"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.CARD_SHOW,
        Topics.CARD_HIDE,
        Topics.ALARM_STOP_REQUESTED,
        Topics.FOREGROUND_SERVICE_START_REQUESTED,
        Topics.FOREGROUND_SERVICE_STOP_REQUESTED,
        Topics.USER_LINK_STATUS_CHANGED,
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.ALARM_RINGING,
        Topics.ALARM_STOPPED,
        Topics.CARD_ACTION,
        Topics.USER_LINK_ENABLE_REQUESTED,
        Topics.APP_FOREGROUND_CHANGED,
        Topics.FOREGROUND_SERVICE_REFUSED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: no alarm card appears in the other users and their Stop does nothing. The alarm still
        // rings, and stops, in the user that owns it exactly as before.
    }
}
