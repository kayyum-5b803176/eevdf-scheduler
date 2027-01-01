package com.eevdf.capabilities.tasklistscreen

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts

object TaskListScreenManifest : CapabilityManifest {
    override val capabilityId = "task-list-screen"
    override val shortName = "timer"
    override val publishes: Set<Topic<*>> = setOf(
        Topics.TIMER_RUNNING_CHANGED,
        // Real publisher of REALTIME_WINDOW_EXPIRED (ListBuilderDelegate),
        // even though task-scheduling is the topic's originally-declared
        // owner — see task-scheduling's manifest.kt for why that capability
        // structurally can't be the one calling bus.publish().
        Topics.REALTIME_WINDOW_EXPIRED,
        // Published exclusively by CurrentTaskOwner — the one place allowed
        // to change "which task is dispatched." See its KDoc and
        // Topics.CURRENT_TASK_CHANGED's KDoc.
        Topics.CURRENT_TASK_CHANGED,
        // Declared by the manifest truth test (7.29.0): used in this capability's code.
        Topics.CARD_HIDE,
        Topics.CARD_SHOW,
        Topics.CARD_USER_HIDE,
        Topics.SOUND_CUE_REQUESTED,
        Topics.WAKE_EDIT_REQUESTED,
        Topics.WAKE_STATE_REQUESTED,
    )
    override val subscribes: Set<Topic<*>> = setOf(
        Topics.TIMER_RUNNING_CHANGED,
        Topics.PHONE_CALL_STATE_CHANGED,
        // The requests other capabilities send to the timer owner, answered for the whole process by TimerOwnerHost
        // (timer.state-requested, a request topic, is answered there too). The phone-call switch and the hover bubble
        // use them; this capability knows nothing about calls.
        Topics.TASK_SELECT_REQUESTED,
        Topics.TIMER_START_REQUESTED,
        Topics.TIMER_PAUSE_REQUESTED,
        Topics.BACKUP_EXPORT_REQUESTED,
        Topics.TIMER_EXPIRED,
        Topics.OVERLAY_SHOWN,
        // Declared by the manifest truth test (7.29.0): used in this capability's code.
        Topics.CARD_ACTION,
        Topics.WAKE_ARMED_CHANGED,
    )
    // The alarm commands it sends to alarm-ringer over the packet network (7.36.0), straight through this router.
    override val calls: Set<Address> = setOf(
        Address("task-links", "place", "place.read"),   // a socket: where each task is shown (7.98.20)
        Address("task-links", "place", "path.read"),   // a socket: the groups above the running task, and for Next
        Address("task-links", "place", "shown.read"),   // a socket: who is hidden with its groups (7.98.22)
        Address("task-links", "place", "content.count"),   // a socket: how many are inside each group (7.98.24)
        Address("task-scheduling", "deadline", "deadline.read"),   // a socket: the deadline budget of each task (7.98.2)
        Address("task-scheduling", "realtime", "realtime.read"),   // a socket: the realtime window of each task (7.98.6)
        Address("task-scheduling", "load", "load.read"),   // a socket: the load in the status bar (7.98.3)
        Address("task-scheduling", "fair", "rank.read"),   // a socket: the RL number of each group (7.98.8)
        Address("task-scheduling", "shares", "share.read"),   // a socket: the share of each row (7.98.7)
        Address("task-scheduling", "shares", "weight.read"),   // a socket: the pinned share of the edit page (7.98.7)
        Address("task-scheduling", "shares", "weight.count"),   // a socket: the weights to save after a change (7.98.7)
        Address("task-scheduling", "shares", "fairness.read"),   // a socket: the fairness in the status bar (7.98.7)
        Address("task-scheduling", "slots", "slot.read"),   // a socket: the Wait tab, and how many wait in a group (7.98.5)
        Address("task-scheduling", "slots", "slot.check"),   // a socket: does a saved task have to wait (7.98.5)
        Address("task-scheduling", "sleep", "wake.read"),   // a socket: who must wake now, and the Sleep tab (7.98.4)
        Address("task-scheduling", "quota", "quota.read"),   // a socket: the quota numbers of each task (7.98.0)
        Address("task-storage", "press.create"),   // every Start / Stop press (7.71.0)
        Address("alarm-ringer", "schedule.start"),
        Address("alarm-ringer", "schedule.pause"),
        Address("alarm-ringer", "schedule.cancel"),
        Address("alarm-ringer", "delay.start"),
        Address("alarm-ringer", "ring.start"),
        Address("alarm-ringer", "ring.stop"),
        Address("multi-device-sync", "start"),   // the toolbar's sync icon (7.80.2)
        Address("multi-device-sync", "status.read"),       // the toolbar dot, when the list is made
    )
    override val answers: Set<RequestTopic<*, *>> = setOf(
        Topics.TIMER_STATE_REQUESTED,
    )
    // 7.68.0: the timer's answer over the packet network, and its announcement as a multicast (the truth is the answer).
    override val serves: Set<Address> = setOf(
        Address("task-list-screen", "read"),   // which task is chosen, does it run, and since when?
        // 7.69.0: the three requests, as unicasts (task-wake sends them; call-autoswitch still uses bus v1).
        Address("task-list-screen", "task.select"),   // chooses a task; starts nothing
        Address("task-list-screen", "start"),   // starts the timer of the chosen task
        Address("task-list-screen", "pause"),   // pauses the timer
        // 7.70.2: answers once the run a backup paused is saved.
        Address("task-list-screen", "backup.wait"),   // answers once the run that a backup paused is saved
        Address("task-list-screen", "task.changed"),   // tasks were saved: the order and INT-A / INT-B are read again (7.78.6)
        Address("task-list-screen", "sync-status.changed"),   // the toolbar dot (7.80.2)
        Address("task-list-screen", "alarm.changed"),         // the alarm was stopped: the card too (7.80.6)
        Address("task-list-screen", "merged-data.changed"),   // rows changed underneath: read the timer again (7.80.2)
    )
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.TIMER_RUNNING_CHANGED)
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.TASK_CHANGED, Multicasts.SYNC_STATUS_CHANGED, Multicasts.MERGED_DATA_CHANGED, Multicasts.ALARM_CHANGED)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // The list screen is the user's main view, not a dependency of other
        // capabilities' correctness. If it is detached (backgrounded, or
        // quarantined by the supervisor) there is no in-memory list state to
        // update: timers keep running in their services, alarms still ring,
        // backups still checkpoint via task-storage, and the screen rebuilds
        // from the database on its next attach.
    }
}

/**
 * `TIMER_EXPIRED`: declared as a subscription above, and now genuinely
 * published (by countdown-timer's `TimerEngine` — see its manifest.kt) —
 * but deliberately NOT subscribed to here with a `bus.subscribe()` call.
 * `TimerEngine` is instantiated directly inside this capability's own
 * `TaskViewModel` (`internal val timerEngine = TimerEngine(bus)`), and
 * `TaskViewModel` already reacts to the same expiry via a direct LiveData
 * observer on that same instance (`timerEngine.expiredTask.observeForever`)
 * — the actual, original mechanism, unrelated to the bus. Subscribing to
 * `TIMER_EXPIRED` here too would be this capability reacting to its own
 * publish, round-tripped through the bus for zero additional information: a
 * pure no-op with overhead, not a real integration. The declared
 * subscription stays (removing it would understate what this capability
 * genuinely does react to, since the underlying fact IS consumed — just not
 * via `bus.subscribe`), but this note exists so nobody "finishes" this one
 * by adding a hollow subscribe call.
 */

/**
 * `OVERLAY_SHOWN`: RESOLVED with a real `bus.subscribe()` call — see
 * `TaskViewModel.subscribeToOverlayShown`. Feeds a coarse
 * `LiveData<taskId>` (`overlayShownTaskId`) intended for the task list to
 * badge/highlight the relevant row; nothing currently reads it from the UI
 * layer, but the data plumbing is real, not a placeholder.
 *
 * `TASK_CONFLICT_DETECTED` (and `conflictedTaskIds`) were retired in
 * v6.38.0 together with the sync conflict dialog — see multi-device-sync's
 * manifest.kt.
 */
