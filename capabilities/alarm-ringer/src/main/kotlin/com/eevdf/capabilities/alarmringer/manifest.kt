package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Priority
import com.eevdf.kernel.network.ResourceProfile

object AlarmRingerManifest : CapabilityManifest {
    override val capabilityId = "alarm-ringer"
    override val shortName = "alarm"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.SYSTEM_RESTORE_REPORTED,       // what it restored, for the bus-log screen
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.TIMER_EXPIRED,
        Topics.REALTIME_WINDOW_EXPIRED,
        // boot-receiver: the system may have forgotten the timer alarm (boot, update, process start): put it back (v6.82.0).
        Topics.SYSTEM_RESTORE_REQUESTED,
    )
    // The alarm commands are packet-network endpoints since 7.36.0, and critical: they are tried even while the supervisor has
    // quarantined this capability, because a timer that cannot be scheduled is a missed alarm.
    override val serves: Set<Address> = setOf(
        Address("alarm-ringer", "schedule.start"),   // plans the alarm for a running timer
        Address("alarm-ringer", "schedule.pause"),   // the timer was paused: takes its alarm away
        Address("alarm-ringer", "schedule.cancel"),   // the timer is over or gone: forgets its alarm
        Address("alarm-ringer", "delay.start"),   // counts down before a timer starts
        Address("alarm-ringer", "ring.start"),   // the time is up: rings, if this phone should
        Address("alarm-ringer", "ring.stop"),   // stops the ringing
        Address("alarm-ringer", "excluded-app.check"),   // is an app of the Exclude App list in front?
        // 7.80.4: Android refused a claim on the foreground service: the "already ringing" guard must not stay set.
        Address("alarm-ringer", "service-claim.changed"),
        // 7.46.0: what the folders answer when the command handler sends them a local packet (flat fields). Each is served by that
        // folder's own endpoint file: schedule/schedule-endpoints.kt, ring/ring-endpoints.kt, screen/screen-endpoints.kt.
        Address("alarm-ringer", "schedule", "saved-timer.plan"),   // saves the timer and sets the alarm in Android
        Address("alarm-ringer", "schedule", "saved-timer.cancel"),   // forgets the saved timer and its alarm
        Address("alarm-ringer", "ring", "sound.start"),   // rings now; only the first time counts
        Address("alarm-ringer", "ring", "countdown.pause"),   // the countdown was paused: no alarm, and the running service is told
        Address("alarm-ringer", "ring", "sound.stop"),   // stops ringing
        Address("alarm-ringer", "ring", "sound.cancel"),   // takes the planned alarm away; a ringing one goes on
        Address("alarm-ringer", "ring", "guard.delete"),   // Android refused the ring: forgets "already ringing", so a later one still rings
        Address("alarm-ringer", "screen", "timer.show"),   // shows the countdown notification
        Address("alarm-ringer", "screen", "delay.show"),   // shows the notification of a delayed start
        Address("alarm-ringer", "screen", "timer.hide"),   // takes the countdown notification away
        Address("alarm-ringer", "screen", "expired.hide"),   // takes the notification of the ended timer away
        Address("alarm-ringer", "screen", "missed.hide"),   // takes the "Missed timer" notice away
        Address("alarm-ringer", "screen", "screen.changed"),   // hears that the app came on the screen or left it (7.80.5)
    )
    // The two reports it hears follow the ordinary rules of the bus (7.80.5).
    override val critical: Set<Address> = serves - setOf(
        Address("alarm-ringer", "screen", "screen.changed"),
        Address("alarm-ringer", "service-claim.changed"),
    )
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.ALARM_CHANGED)   // it rings, or was stopped (7.80.6)
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.SERVICE_CLAIM_CHANGED, Multicasts.SCREEN_CHANGED)
    // Critical (7.44.0): the alarm is never queued or refused by the network's limits; its own handlers are not capped either.
    override val profile = ResourceProfile(priority = Priority.CRITICAL)
    // What it sends: the two ring-decision questions it asks when a timer expires (7.37.0) and its claims on `foreground-service`
    // (7.38.0). The command handler is in the top folder and leaves straight through this router; the expiry, the foreground
    // service and the stop receiver are in `ring/` and leave by its switch file first (`switchCalls`).
    override val calls: Set<Address> = setOf(
        Address("app-foreground", "user.check"),
        Address("multi-device-sync", "alarm", "ring.check"),
        // The countdown / delay / expired notifications are claims on `foreground-service`.
        Address("foreground-service", "claim.start"),
        Address("foreground-service", "claim.stop"),
        Address("notification", "post"),     // the silent "Missed timer" notice after a boot (v6.82.0)
        Address("notification", "cancel"),
    )
    override val switchCalls: Map<String, Set<Address>> = mapOf(
        "ring" to setOf(
            Address("app-foreground", "user.check"),
            Address("multi-device-sync", "alarm", "ring.check"),
            Address("foreground-service", "claim.start"),
            Address("foreground-service", "claim.stop"),
            Address("notification", "cancel"),
        ),
        // 7.46.0: the countdown and expired claims are made from `screen/screen-endpoints.kt`.
        "screen" to setOf(
            Address("foreground-service", "claim.start"),
            Address("foreground-service", "claim.stop"),
            Address("notification", "cancel"),
        ),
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
 * the `alarm.ring.start` endpoint, and `REALTIME_WINDOW_EXPIRED`'s
 * task-id payload can't be safely matched against this capability's
 * name-only `AlarmState` without a task-storage dependency this capability
 * deliberately doesn't have.
 */

/**
 * ALSO ANSWERS the `alarm.excluded-app.check` endpoint (v6.79.0), asked by task-wake before it posts a wake alert with the
 * app closed: is an app on the Exclude App list in front? (`bus.respondTo`, so it is not in the sets above.) It is the same
 * foreground-app read and list the expired timer uses; any failure answers no.
 *
 * ALSO ANSWERS `Topics.SYSTEM_RESTORE_REQUESTED` (v6.82.0, from boot-receiver): the saved timer alarm is put back into
 * AlarmManager with its original trigger time ([TimerRestorePlan]); a timer more than 2 minutes late gets a silent "Missed
 * timer" notice and finishes, with one ring, when the app is opened; 2 minutes late or less rings as a normal expiry.
 *
 * ALSO ASKS the `app.user.check` endpoint (v6.81.0, answered by app-foreground) when a timer expires and the
 * "Foreground user" setting is on: a user that is not in front takes the same silent path as below. No answer within 1 s
 * means in front: the alarm rings.
 *
 * ALSO ASKS the `sync.ring.check` endpoint (v6.42.0) when a timer
 * expires: multi-device-sync answers whether THIS phone should make a sound
 * (Handover mode keeps the other phones silent). No answer within 1 s means
 * ring. A silent alarm still posts its notification (no banner, no
 * full-screen screen) and reports `alarm.changed` with silent = true, which
 * sound and vibration skip; stopping works exactly as for a ringing alarm.
 */
