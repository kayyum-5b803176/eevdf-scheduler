package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

object AlarmRingerManifest : CapabilityManifest {
    override val capabilityId = "alarm-ringer"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.ALARM_RINGING,
        Topics.ALARM_STOPPED,
        // The countdown / delay / expired notifications are claims on `foreground-service`.
        Topics.FOREGROUND_SERVICE_START_REQUESTED,
        Topics.FOREGROUND_SERVICE_STOP_REQUESTED,
        Topics.NOTIFICATION_CANCEL_REQUESTED,
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.ALARM_TIMER_START_REQUESTED,
        Topics.ALARM_TIMER_PAUSE_REQUESTED,
        Topics.ALARM_TIMER_EXPIRE_REQUESTED,
        Topics.ALARM_STOP_REQUESTED,
        Topics.ALARM_CANCEL_SCHEDULED_REQUESTED,
        Topics.ALARM_DELAY_START_REQUESTED,
        Topics.TIMER_EXPIRED,
        Topics.REALTIME_WINDOW_EXPIRED,
        Topics.FOREGROUND_SERVICE_REFUSED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If alarm-ringer is unavailable, in-app alarm commands are dropped —
        // but the AlarmManager entry scheduled at timer-start time is owned by
        // the OS, not this process, so a genuinely expiring timer STILL fires
        // and still wakes the device. That is the doze-immune path, and it is
        // deliberately not dependent on this capability being attached.
    }
}

/**
 * RESOLVED — both `TIMER_EXPIRED` and `REALTIME_WINDOW_EXPIRED` (previously
 * dead) now have real, deliberately diagnostic-only subscribers; see
 * [TimerExpiryHandler]'s KDoc for why neither re-triggers or stops the
 * alarm — `TIMER_EXPIRED` would double-fire against the already-real
 * `ALARM_TIMER_EXPIRE_REQUESTED`, and `REALTIME_WINDOW_EXPIRED`'s
 * task-id payload can't be safely matched against this capability's
 * name-only `AlarmState` without a task-storage dependency this capability
 * deliberately doesn't have.
 */

/**
 * ALSO ANSWERS `Topics.EXCLUDED_APP_IN_FRONT_REQUESTED` (v6.79.0), asked by task-wake before it posts a wake alert with the
 * app closed: is an app on the Exclude App list in front? (`bus.respondTo`, so it is not in the sets above.) It is the same
 * foreground-app read and list the expired timer uses; any failure answers no.
 *
 * ALSO ASKS `Topics.ALARM_SHOULD_RING_REQUESTED` (v6.42.0) when a timer
 * expires: multi-device-sync answers whether THIS phone should make a sound
 * (Handover mode keeps the other phones silent). No answer within 1 s means
 * ring. A silent alarm still posts its notification (no banner, no
 * full-screen screen) and publishes ALARM_RINGING with silent = true, which
 * sound and vibration skip; stopping works exactly as for a ringing alarm.
 *
 * ALSO ASKS `Topics.USER_LINK_MAY_RING_REQUESTED` (v6.85.0) right after that: user-link answers whether THIS Android
 * user of the phone should make the sound (only one user rings). It may wait a few seconds for the user in front; no
 * answer within the shared limit means ring. A "no" takes the same silent path.
 */
