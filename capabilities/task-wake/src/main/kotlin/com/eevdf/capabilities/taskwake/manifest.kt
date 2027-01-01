package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics

/**
 * Scheduled wake: a task can be set to "wake" at a date/time (alarm) or after a duration
 * (timer); when it comes due it asks to preempt the current task, by scheduler class.
 *
 * Everything this capability says to the rest of the app goes through the bus — see
 * [WakeCoordinator]. No other capability imports anything from here, and this one imports
 * none of theirs: it listens to which task is current, ASKS task-list-screen to select a task
 * (`scheduler.task-select-requested`), publishes the preempt card for timer-card to show in
 * the timer card's place (`card.show`, answered by `card.action`), and asks sound and vibration to ring a profile
 * (`wake.alert-requested`). It also handles CLASS wakes — a deadline or realtime task that became runnable by
 * itself (`scheduler.class-task-woke`) — deciding by Linux's wakeup-preemption rules and raising the same card
 * and alert; with the app closed the alert holds the process and lights the screen like an expired timer. It also
 * ASKS the `alarm.excluded-app.check` endpoint (v6.79.0, answered by alarm-ringer, not in the sets above): an
 * excluded app in front means the alert's banner is posted silently, as for the timer. And, with the "Foreground user"
 * setting on, it ASKS the `app.user.check` endpoint (v6.81.0, answered by app-foreground): a user that is not in
 * front stays silent, as in Handover. No answer means in front: the alert rings.
 * It also raises the class END card — a deadline budget spent / a realtime window closed while that task or one inside it
 * is running — announced on `scheduler.class-task-closed` (the mirror of `class-task-woke`), with Dismiss and Pause; Pause publishes `timer.pause-requested`, and what is running (and since when) is
 * asked with `timer.state-requested` (v6.86.0).
 * Its two dialogs (prompt, state popup) live in its own
 * [WakeHostActivity], so no screen needs them.
 */
object TaskWakeManifest : CapabilityManifest {
    override val capabilityId = "task-wake"
    override val shortName = "wake"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.WAKE_ARMED_CHANGED,
        Topics.CARD_SHOW,
        Topics.CARD_HIDE,
        Topics.TASK_SELECT_REQUESTED,
        Topics.WAKE_ALERT_REQUESTED,
        Topics.WAKE_ALERT_STOP_REQUESTED,
        Topics.SYSTEM_RESTORE_REPORTED,     // what it restored, for the bus-log screen
        // Class wakes: its own realtime-window / deadline-period transitions (task-storage publishes the sleep and slot ones).
        Topics.CLASS_TASK_WOKE,
        // The mirror: a window closed / a budget spent while it ran (its own alarm, a re-plan). Heard by itself, which raises the card.
        Topics.CLASS_TASK_CLOSED,
        // A class END card's Pause asks the timer's owner (task-list-screen) to pause the running timer.
        Topics.TIMER_PAUSE_REQUESTED,
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.CURRENT_TASK_CHANGED,
        Topics.WAKE_EDIT_REQUESTED,
        Topics.WAKE_STATE_REQUESTED,
        Topics.CARD_ACTION,
        Topics.WAKE_PROFILE_SET,
        Topics.CLASS_TASK_WOKE,
        Topics.CLASS_TASK_CLOSED,
        Topics.TIMER_RUNNING_CHANGED, // the timer started / paused: which class END could come has changed
        // boot-receiver: the system may have forgotten the alarms (boot, update, process start): put them back (v6.82.0).
        Topics.SYSTEM_RESTORE_REQUESTED,
    )
    override val asks: Set<RequestTopic<*, *>> = setOf(
        Topics.TIMER_STATE_REQUESTED,
    )
    // What it sends: its ring-decision questions (7.37.0) and its claim on `foreground-service` while an alert is up with the app
    // closed (7.38.0). They all leave from `alert/` (7.43.0), so each goes out by that folder's switch file first (`switchCalls`).
    override val calls: Set<Address> = setOf(
        Address("task-scheduling", "realtime", "realtime.read"),   // a socket: when a realtime window opens and closes (7.98.6)
        Address("task-scheduling", "deadline", "deadline.read"),   // a socket: when a budget is spent and when the next period starts (7.98.2)
        Address("multi-device-sync", "alarm", "wake.check"),
        Address("alarm-ringer", "excluded-app.check"),
        Address("app-foreground", "user.check"),
        // With the app closed the alert claims the foreground service (keeps the process alive, shows the alert notification).
        Address("foreground-service", "claim.start"),
        Address("foreground-service", "claim.stop"),
        Address("notification", "post"),     // the notices (wake due / missed / skipped), and the alert when the claim did not hold
        Address("notification", "cancel"),
        Address("notification", "read"),     // is the alert's notice really showing? asked a moment after the ring (7.94.4)
        // 7.68.0: the timer owner's answer, asked over the packet network.
        Address("task-list-screen", "read"),
        // 7.69.0: pause (class-end card) and select (wake, return), sent without waiting as before.
        Address("task-list-screen", "pause"),
        Address("task-list-screen", "task.select"),
    )
    // 7.51.0: what `alert/` answers when the other folders (and the coordinator) send it a local packet with flat fields. They are served by
    // `alert/alert-endpoints.kt`; the senders are `scheduled/scheduled-wakes.kt`, `class-wake/class-wakes.kt` and `wake-coordinator.kt`.
    override val serves: Set<Address> = setOf(
        Address("task-wake", "alert", "missed.show"),   // the silent "Missed wake" notice
        Address("task-wake", "alert", "notice.show"),   // a plain notice about a wake
        Address("task-wake", "alert", "notice.hide"),   // takes a wake's notice away
        Address("task-wake", "alert", "prompt.show"),   // opens the page that sets a wake
        Address("task-wake", "alert", "state.show"),   // opens the page that shows a wake's state
        // 7.54.0: the card slot and the ring, asked for by the other folders.
        Address("task-wake", "alert", "card.show"),   // puts a card up when the place is free; the answer says whether
        Address("task-wake", "alert", "card.hide"),   // takes that card down
        Address("task-wake", "alert", "ring.start"),   // alerts for a wake, once
        Address("task-wake", "alert", "ring.stop"),   // ends the alert
        // 7.52.0: served by `class-wake/class-wake-endpoints.kt`; the sender is `class-end/class-ends.kt`.
        Address("task-wake", "class-wake", "class-card.hide"),   // takes the class card down
        // 7.55.0: the last calls between the folders.
        Address("task-wake", "class-wake", "class-alarm.plan"),   // works out the next class alarm again
        Address("task-wake", "class-end", "class-end.check"),   // is any class-end alert switched on?
        Address("task-wake", "class-end", "class-end.plan"),   // when the next class end comes; 0 for none
        Address("task-wake", "class-end", "class-end.show"),   // announces the class ends that have come
        Address("task-wake", "class-end", "class-timer.changed"),
        Address("task-wake", "scheduled", "task.select"),   // asks for that task to be chosen; starts nothing
        // 7.68.0: where the timer's multicast `timer.changed` arrives.
        Address("task-wake", "timer.changed"),
        Address("task-wake", "screen.changed"),   // the app came on the screen: show what waits (7.80.4)
        Address("task-wake", "merged-data.changed"),   // a restored backup (7.70.2) or another device (7.78.0) brought or answered wakes
        Address("task-wake", "task.changed"),   // tasks were saved: the next class-wake alarm is planned again (7.78.6)
    )
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.TIMER_RUNNING_CHANGED, Multicasts.TASK_CHANGED, Multicasts.MERGED_DATA_CHANGED, Multicasts.SCREEN_CHANGED)
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.WAKE_CHANGED)   // 7.78.0: the sync sends it on
    override val switchCalls: Map<String, Set<Address>> = mapOf(
        // A folder's packet leaves by its own switch file first, so each folder lists what it sends (the coordinator is in the top folder: no switch).
        "scheduled" to setOf(
            Address("task-list-screen", "task.select"),
            Address("task-wake", "class-end", "class-timer.changed"),
            Address("task-wake", "alert", "missed.show"),
            Address("task-wake", "alert", "notice.show"),
            Address("task-wake", "alert", "notice.hide"),
            Address("task-wake", "alert", "card.show"),
            Address("task-wake", "alert", "card.hide"),
            Address("task-wake", "alert", "ring.start"),
            Address("task-wake", "alert", "ring.stop"),
        ),
        "class-wake" to setOf(
            Address("task-wake", "class-end", "class-end.check"),
            Address("task-wake", "class-end", "class-end.plan"),
            Address("task-wake", "class-end", "class-end.show"),
            Address("task-wake", "scheduled", "task.select"),
            Address("task-wake", "alert", "missed.show"),
            Address("task-wake", "alert", "notice.hide"),
            Address("task-wake", "alert", "card.show"),
            Address("task-wake", "alert", "card.hide"),
            Address("task-wake", "alert", "ring.start"),
            Address("task-wake", "alert", "ring.stop"),
        ),
        "class-end" to setOf(
            Address("task-wake", "class-wake", "class-card.hide"),
            Address("task-wake", "class-wake", "class-alarm.plan"),
            Address("task-wake", "alert", "card.show"),
            Address("task-wake", "alert", "card.hide"),
            Address("task-wake", "alert", "ring.start"),
            Address("task-wake", "alert", "ring.stop"),
            Address("task-list-screen", "read"),
            Address("task-list-screen", "pause"),
        ),
        "alert" to setOf(
            Address("multi-device-sync", "alarm", "wake.check"),
            Address("alarm-ringer", "excluded-app.check"),
            Address("app-foreground", "user.check"),
            Address("foreground-service", "claim.start"),
            Address("foreground-service", "claim.stop"),
            Address("notification", "post"),
            Address("notification", "cancel"),
            Address("notification", "read"),
        ),
    )
    override val answers: Set<RequestTopic<*, *>> = setOf(
        Topics.WAKE_PROFILE_QUERY,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // Unavailable → the wake icon's taps and the profile choice are dropped, and an armed
        // wake does nothing when it comes due. The AlarmManager entry belongs to the OS and
        // survives; the wake is picked up again the next time this capability is attached.
        // If `notification` is unavailable, the "wake due / missed" notice simply is not shown
        // while the app is closed; the preempt card still appears when the app is opened.
    }
}
