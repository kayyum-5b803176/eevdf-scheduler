package com.eevdf.capabilities.userlink

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * Cross-user cards: carries an expired-alarm card between the Android users of one phone, and the Stop back.
 * Shares EVERY card this user shows with the other users, shows theirs here, and answers their button presses (a Stop, a
 * Start/Pause, a Preempt) on the user that holds the card. Also ANSWERS `Topics.USER_LINK_HAND_OFF_REQUESTED` (task-wake,
 * 6.86.0): a wake lives in one user only, so the ring is handed to the user the person is in.
 * Also ANSWERS `Topics.USER_LINK_MAY_RING_REQUESTED`, asked by alarm-ringer and task-wake: only one Android user of the
 * phone makes the sound (the foreground user, else the one that ran the timer last, else the next after a short wait).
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
        // Cards of another user, pressed here, are answered on the user that holds them; a wake rung here for another user.
        Topics.CARD_ACTION,
        Topics.WAKE_ALERT_REQUESTED,
        Topics.WAKE_ALERT_STOP_REQUESTED,
        Topics.NOTIFICATION_POST_REQUESTED,
        Topics.NOTIFICATION_CANCEL_REQUESTED,
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.ALARM_RINGING,
        Topics.ALARM_STOPPED,
        Topics.CARD_ACTION,
        Topics.USER_LINK_ENABLE_REQUESTED,
        Topics.APP_FOREGROUND_CHANGED,
        Topics.FOREGROUND_SERVICE_REFUSED,
        // Every card this user shows is shared with the other users.
        Topics.CARD_SHOW,
        Topics.CARD_HIDE,
        // Who ran the timer last, for the ring order.
        Topics.TIMER_START_REQUESTED,
        Topics.ALARM_TIMER_START_REQUESTED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: every user rings as before (a request nobody answers means ring), no alarm card appears in
        // the other users and their Stop does nothing. The alarm still rings, and stops, in the user that owns it
        // exactly as before.
    }
}
