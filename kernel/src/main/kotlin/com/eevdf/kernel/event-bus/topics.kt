package com.eevdf.kernel.eventbus

/**
 * A type-safe event topic. [T] is the payload type carried by this topic —
 * the compiler, not a convention, enforces that a subscriber's handler
 * matches what a publisher actually sends.
 *
 * @param retained When true, [EventBus.publish] keeps the most recent payload
 *   so a capability that subscribes *after* the event already fired can still
 *   ask for it via [EventBus.getLast] — e.g. a screen that attaches after
 *   `task.saved` already happened once. Fan-out to live subscribers is
 *   unaffected either way; this only adds a synchronous "what's the last
 *   value" read path on top of the same publish call.
 */
data class Topic<T>(val name: String, val retained: Boolean = false)

/**
 * Payload for [Topics.PHONE_CALL_STATE_CHANGED].
 */
enum class CallState { STARTED, ENDED }

/**
 * Payload for [Topics.TIMER_RUNNING_CHANGED].
 *
 * REPLACES the three global `var`s that used to live on `BubbleEventBus`
 * (`timerRunning`, `anyTimerRunning`, `callTaskRunning`).
 *
 * Why a snapshot rather than three separate topics: the three flags were
 * always written together, in the same statement block, at all six call
 * sites. Splitting them into separate topics would let a subscriber observe
 * a torn combination that never existed (e.g. `callTaskRunning = true` while
 * `anyTimerRunning` is still false). One immutable snapshot makes that
 * impossible by construction.
 */
data class TimerRunningState(
    /** True while any task timer is active, regardless of which task. */
    val anyTimerRunning: Boolean = false,
    /** True when the currently active timer belongs to the call-assigned task. */
    val callTaskRunning: Boolean = false,
    /** True while the call task timer is running. Legacy flag, kept 1:1. */
    val timerRunning: Boolean = false,
)

/**
 * The fixed catalogue of known topics (rule 3: capabilities never call each
 * other directly — every cross-capability signal is one of these constants).
 * Add new topics here as new capabilities need them; never hardcode a topic
 * string inline in a capability.
 */
object Topics {
    /** Published by countdown-timer. Payload: the expired task's id. */
    val TIMER_EXPIRED = Topic<String>("timer.expired")

    /**
     * Published by alarm-ringer. Payload: [AlarmRingingEvent] (task name + type).
     *
     * Retained: a best-effort echo of the last alarm that started ringing, so
     * a subscriber attaching after the fact (rather than being live at the
     * moment of the event) has something to read via
     * `bus.getLast(Topics.ALARM_RINGING)`. NOT the authoritative "is an alarm
     * ringing right now" check — that already exists as
     * `kernel/contracts/AlarmRingingQuery`, a synchronous query against
     * AlarmScheduler's real persisted state, used specifically for cold-start
     * recovery. This retained value can go stale (e.g. after
     * `Topics.ALARM_STOPPED`, since retention isn't cleared on a different
     * topic firing) — treat it as "the last alarm.ringing payload", not as
     * live ringing state.
     */
    val ALARM_RINGING = Topic<AlarmRingingEvent>("alarm.ringing", retained = true)

    /** Published by alarm-ringer. Payload: the stopped task's id. */
    val ALARM_STOPPED = Topic<String>("alarm.stopped")

    /**
     * Published by task-list-screen's `ListBuilderDelegate` (the RT-window
     * transition-detection point — see its own KDoc), not by task-scheduling
     * despite the name suggesting otherwise; see task-scheduling's
     * manifest.kt for why that capability structurally can't be the
     * publisher. Payload: the task id whose RT window closed.
     */
    val REALTIME_WINDOW_EXPIRED = Topic<String>("realtime-window.expired")

    /** Published by task-storage. Payload: the saved task's id. */
    val TASK_SAVED = Topic<String>("task.saved")

    /** Published by the platform call-state receiver. Payload: started/ended. */
    val PHONE_CALL_STATE_CHANGED = Topic<CallState>("phone.call-state-changed")

    /** Published by call-autoswitch. Payload: the task id the overlay now shows. */
    val OVERLAY_SHOWN = Topic<String>("overlay.shown")


    /** Published by backup-restore. Payload: unused (Unit) — a pure signal. */
    val BACKUP_EXPORT_REQUESTED = Topic<Unit>("backup.export-requested")

    // ── Restore (published by backup-restore, carried out by multi-device-sync) ─
    //
    // REPLACES `backup.import-requested`, which asked task-storage to CLOSE
    // the database so backup-restore could overwrite the .db file and kill
    // the process. Nothing closes or replaces the database any more: a
    // restore reads the backup's rows and writes them into the live database
    // as ordinary edits, through the same merge engine sync uses. That is
    // why the engine's owner (multi-device-sync) is the subscriber, and why a
    // restore can no longer collide with a sync or leave a closed Room
    // handle behind.

    /**
     * Published by backup-restore once it has unpacked the backup's database
     * to a private file. Subscribed by multi-device-sync, which answers with
     * [BACKUP_RESTORE_FINISHED]. The handler returns immediately and does the
     * work on its own coroutine — a restore can take longer than the bus's
     * hang timeout allows a handler to run.
     */
    val BACKUP_RESTORE_REQUESTED = Topic<BackupRestoreRequest>("backup.restore-requested")

    /** Published by multi-device-sync when a requested restore ends, successfully or not. */
    val BACKUP_RESTORE_FINISHED = Topic<BackupRestoreResult>("backup.restore-finished")

    /**
     * Asked by backup-restore, answered by multi-device-sync: the automatic
     * safety copies currently kept (taken before a restore and before first
     * joining a sync group), newest first, as absolute file paths.
     */
    val SAFETY_COPIES_REQUESTED = RequestTopic<Unit, List<String>>("backup.safety-copies-requested")

    // ── Sync (published by multi-device-sync unless noted) ───────────────────
    //
    // Every step of a sync is a topic, so the event-log screen shows what
    // actually happened — what was written to the card, what arrived, what
    // went wrong — not just that "a sync ran".

    /**
     * The sync feature's current state, for anything that displays it (the
     * toolbar dot in task-list-screen). Retained, so a screen that opens
     * later still learns the current state. Replaces task-list-screen
     * reading `MultiUserSyncManager.syncState` by direct import.
     */
    val SYNC_STATUS_CHANGED = Topic<SyncStatus>("sync.status-changed", retained = true)

    /**
     * Published by whoever wants a sync right now (task-list-screen's toolbar
     * icon). Payload: unused. Replaces the direct
     * `MultiUserSyncManager.scheduleExport()` calls.
     */
    val SYNC_NOW_REQUESTED = Topic<Unit>("sync.now-requested")

    /** This member's own changes were written to the shared folder. */
    val SYNC_LOCAL_PUBLISHED = Topic<SyncLocalPublished>("sync.local-published")

    /**
     * Changes made elsewhere (another user, a restore) were merged into the
     * live database. Subscribed by task-list-screen, which re-reads whatever
     * it keeps in memory — the running timer above all — instead of the app
     * being restarted, which is what used to happen here.
     */
    val SYNC_REMOTE_APPLIED = Topic<SyncRemoteApplied>("sync.remote-applied")

    /** A sync could not complete. Payload: a short human-readable reason. Nothing is lost; it is retried. */
    val SYNC_FAILED = Topic<String>("sync.failed")

    /**
     * An exchange with the other phone over Bluetooth finished. Published by
     * multi-device-sync; read by the event log. What arrived is merged by the
     * normal sync that follows (and reported through [SYNC_REMOTE_APPLIED]).
     */
    val SYNC_DEVICE_EXCHANGED = Topic<SyncDeviceExchanged>("sync.device-exchanged")

    /** Housekeeping worth seeing in the log: snapshot written/loaded, damaged lines skipped, safety copy taken. */
    val SYNC_MAINTENANCE = Topic<String>("sync.maintenance")

    /**
     * Published by task-list-screen AND call-autoswitch — both are
     * authoritative at different moments (the list screen when the user
     * starts/stops a timer; call-autoswitch when it auto-switches on an
     * incoming call). Subscribed by both, each keeping a local copy for
     * synchronous reads.
     *
     * This replaces `BubbleEventBus`'s global mutable flags. Nothing is
     * shared any more: each capability owns its own snapshot and learns
     * about the other's changes through this topic.
     */
    val TIMER_RUNNING_CHANGED = Topic<TimerRunningState>("timer.running-changed")

    /**
     * Published by call-autoswitch when the user taps the floating bubble;
     * subscribed by task-list-screen.
     *
     * Replaces `BubbleEventBus.onBubbleTap`, a nullable global callback that
     * MainActivity assigned in onCreate and had to remember to null out in
     * onDestroy — its own KDoc carried a LEAK WARNING saying so. A bus
     * subscription is unregistered by capability id instead, so forgetting
     * cannot retain an Activity.
     */
    val BUBBLE_TAPPED = Topic<Unit>("overlay.bubble-tapped")

    // ── Alarm commands (published by countdown-timer / notice-phase, ─────────
    // subscribed by alarm-ringer). Replace the 6 one-way methods of the old
    // AlarmController contract interface — see alarm-ringer's
    // AlarmCommandHandler for the subscriber side and its manifest.kt for why
    // the 7th method (ringingAlarm(), a genuine synchronous query) did NOT
    // become a topic.

    val ALARM_TIMER_START_REQUESTED = Topic<AlarmTimerStartRequest>("alarm.timer-start-requested")
    val ALARM_TIMER_PAUSE_REQUESTED = Topic<Unit>("alarm.timer-pause-requested")
    val ALARM_TIMER_EXPIRE_REQUESTED = Topic<AlarmTimerExpireRequest>("alarm.timer-expire-requested")
    val ALARM_STOP_REQUESTED = Topic<Unit>("alarm.stop-requested")
    val ALARM_CANCEL_SCHEDULED_REQUESTED = Topic<Unit>("alarm.cancel-scheduled-requested")
    val ALARM_DELAY_START_REQUESTED = Topic<AlarmDelayStartRequest>("alarm.delay-start-requested")

    /**
     * Asked by alarm-ringer the moment a timer expires: "should THIS phone
     * make a sound?" Payload: the task name. Answered by multi-device-sync
     * from memory (no disk access), according to the ring mode shared by the
     * synced phones: Swarm → yes; Handover → only the phone used last, unless
     * that phone cannot be reached right now. No answer (sync not set up, or a
     * timeout) means ring — an extra ring is better than a missed one.
     */
    val ALARM_SHOULD_RING_REQUESTED = RequestTopic<String, Boolean>("alarm.should-ring-requested")

    /**
     * "Is an app on the user's Exclude App list in front right now?" Asked by task-wake before it posts a wake alert with
     * the app closed: an excluded app in front means the alert's banner is posted silently (no heads-up peek over the
     * video or the camera), as an expired timer's is. Answered by alarm-ringer, which owns the foreground-app detection
     * (a UsageStatsManager read). No answer, a read that fails, or no usage access all mean no: the banner shows.
     */
    val EXCLUDED_APP_IN_FRONT_REQUESTED = RequestTopic<Unit, Boolean>("alarm.excluded-app-in-front-requested")

    /**
     * "Is THIS Android user the one in the foreground right now?" (a phone can have several users, each running its own
     * copy of the app; only one is in front). Asked by alarm-ringer (expired timer) and task-wake (wake alert) when the
     * "Foreground user" setting is on, to decide whether to stay silent. Answered by app-foreground, which checks live
     * and never remembers a "no". No answer, an error, or a timeout all mean yes: ring — an extra ring is better than a
     * missed one.
     */
    val USER_FOREGROUND_REQUESTED = RequestTopic<Unit, Boolean>("app.user-foreground-requested")

    // ── System restore (published by capabilities/boot-receiver) ──────────────
    // AlarmManager forgets every alarm when the phone reboots, when the app is updated, and when it is force-stopped.
    // `boot-receiver` is the one place that listens to those system triggers and says so here; each feature that keeps
    // something time-critical (an alarm, a scheduled job, a configuration) subscribes and rebuilds it from its own saved
    // data. Handlers must be idempotent (boot and process start often both fire) and finish well inside the bus's 5 s limit.

    /**
     * The phone booted and was unlocked, the app was updated, or the app process started: put alarms and
     * configuration back. Published only when Settings → platform → alarm → "Restore alarms after reboot" is on.
     * Published by boot-receiver; subscribed by every capability that owns an AlarmManager alarm (alarm-ringer, task-wake).
     */
    val SYSTEM_RESTORE_REQUESTED = Topic<RestoreRequest>("system.restore-requested")

    /** One line from each participant saying what it restored — here only for the event-log screen. */
    val SYSTEM_RESTORE_REPORTED = Topic<String>("system.restore-reported")

    // ── Overlay commands (published by task-list-screen, subscribed by ───────
    // call-autoswitch). Replace the 2 methods of the old OverlayController.

    val OVERLAY_CALL_STARTED_REQUESTED = Topic<Unit>("overlay.call-started-requested")
    val OVERLAY_CALL_ENDED_REQUESTED = Topic<Unit>("overlay.call-ended-requested")

    // ── Accessibility (the `accessibility` capability owns the app's ONE accessibility service, ───
    // the way `notification` owns notifications: others send plain data, it does the Android work). v6.83.0.

    /**
     * What the hover bubble should be right now, as the call logic sees it. Published by call-autoswitch only when it
     * changes; the latest one is RETAINED so a service that connects after the publish (the system binds it on its own
     * schedule) still finds it with `getLast`. Drag, snapping, rotation, keyboard and app-in-front checks happen inside
     * `accessibility` and never travel on the bus.
     */
    val ACCESSIBILITY_BUBBLE_WANTED = Topic<BubbleWanted>("accessibility.bubble-wanted", retained = true)

    /** The bubble was tapped (not dragged). One event per tap. */
    val ACCESSIBILITY_BUBBLE_TAPPED = Topic<Unit>("accessibility.bubble-tapped")

    /** The bubble really appeared (true) or went away (false). Only on a change, so it is quiet. */
    val ACCESSIBILITY_BUBBLE_VISIBLE_CHANGED = Topic<Boolean>("accessibility.bubble-visible-changed")

    /** Is the app's accessibility service switched on in Android's settings? (Enabled, not necessarily connected yet.) */
    val ACCESSIBILITY_STATUS_REQUESTED = RequestTopic<Unit, Boolean>("accessibility.status-requested")

    // ── Call switching mode (v6.84.0): the hover bubble is a saved on / off switch for the phone-call task switch. ───
    // GREEN (true, the default): a call switches to the call task and a call end switches back. BLUE (false): calls switch
    // nothing. Saved in the database (task-storage, a device-local table), asked over the bus by call-autoswitch.

    /** Is call switching on (green)? Answered with true when nothing is saved yet, or when it cannot be read. */
    val CALL_SWITCH_MODE_REQUESTED = RequestTopic<Unit, Boolean>("call-switch.mode-requested")

    /** Save the mode (true = green, false = blue). Answered with the value now stored, so the caller knows it was written. */
    val CALL_SWITCH_MODE_SET_REQUESTED = RequestTopic<Boolean, Boolean>("call-switch.mode-set-requested")

    // ── Sound / vibration (published+subscribed by capabilities/sound and ────
    // capabilities/vibration respectively — the two capabilities never call
    // each other or anything else directly; every trigger and every actual
    // playback action is a topic, specifically so the event-log screen shows
    // the real thing that happened, not just the upstream request for it.

    /**
     * Published by task-list-screen's `NoticeStateMachine` (replaces the old
     * direct `SoundManager.playExecuteSound()`/`playWaitSound()` calls).
     * Subscribed by `sound`.
     */
    val SOUND_CUE_REQUESTED = Topic<SoundCue>("sound.cue-requested")

    /**
     * Published by settings-screens' `ProfileSettingsActivity` (replaces the
     * old direct `VibrationManager.preview()` call). Payload: the pattern id
     * being previewed — see `VibrationPrefs.PATTERNS` in settings-storage for
     * what that id indexes into. Subscribed by `vibration`.
     */
    val VIBRATION_PREVIEW_REQUESTED = Topic<Int>("vibration.preview-requested")

    /**
     * Published by `sound` itself, right after a sound genuinely starts
     * playing — whether triggered by [ALARM_RINGING] or [SOUND_CUE_REQUESTED].
     * Payload: a short human-readable description of what started, e.g.
     * `"alarm:ALARM"` or `"cue:EXECUTE"` — not itself meant to be parsed by
     * another capability, just to be legible in the event log.
     */
    val SOUND_STARTED = Topic<String>("sound.started")

    /**
     * Published by `sound`, right after it stops playing in response to
     * [ALARM_STOPPED]. Payload: unused (Unit) — a pure signal. NOT published
     * for [SOUND_CUE_REQUESTED] playback, which is one-shot and
     * self-terminating with no explicit stop call to hang this off of (see
     * `SoundCueHandler`'s KDoc).
     */
    val SOUND_STOPPED = Topic<Unit>("sound.stopped")

    /** Vibration's equivalent of [SOUND_STARTED] — same payload shape and reasoning. */
    val VIBRATION_STARTED = Topic<String>("vibration.started")

    /** Vibration's equivalent of [SOUND_STOPPED] — same payload shape and reasoning. */
    val VIBRATION_STOPPED = Topic<Unit>("vibration.stopped")

    // ── Notification (published+subscribed by capabilities/notification) ─────
    //
    // A built Notification needs Android types (Notification, PendingIntent)
    // that can never appear in a kernel-declared Topic's payload (rule 1 —
    // kernel stays pure Kotlin/JVM, no Android import is ever valid here,
    // permanently). So requesters send PLAIN DATA ([NotificationContent]) and
    // `notification` does the platform work; cancel has a plain (Int id)
    // payload. Post/update and cancel are the one route into the platform.

    /** Published by whoever wants a notification gone. Payload: the notification id. */
    val NOTIFICATION_CANCEL_REQUESTED = Topic<Int>("notification.cancel-requested")

    /** Published by `notification`, right after it actually cancels. Payload: the notification id. */
    val NOTIFICATION_CANCELLED = Topic<Int>("notification.cancelled")

    // ── Notification: post / update ───────────────────────────────────────────
    //
    // The "build" half the note above says cannot be on the bus is solved by
    // sending PLAIN DATA instead of a built `Notification`: [NotificationContent]
    // holds only Strings, Ints and enums. The notification capability turns it
    // into the real platform notification (channel, icon, PendingIntent) — it is
    // the only code that does. Posting the same `id` again updates in place.

    /** Published by whoever wants a notification shown or updated. Handled by `notification`. */
    val NOTIFICATION_POST_REQUESTED = Topic<NotificationContent>("notification.post-requested")

    /** Published by `notification`, right after it posted. Payload: the notification id. */
    val NOTIFICATION_POSTED = Topic<Int>("notification.posted")

    // ── Foreground service (published+subscribed by capabilities/foreground-service) ──
    //
    // Android makes "keep this process alive" a service that must call
    // startForeground() itself, with a real Notification, within ~5 s. That is
    // platform plumbing every long-running feature needs identically, so ONE
    // capability owns the service and every feature just asks over the bus:
    // "keep me alive, showing this" / "I no longer need to be alive".
    // An owner is one feature's claim (e.g. "sync-link"); the service runs for
    // as long as at least one owner holds a claim. Requesting an owner that is
    // already held replaces its content (that is how a notification is updated).

    /** Acquire or update a claim. Handled by `foreground-service`. */
    val FOREGROUND_SERVICE_START_REQUESTED =
        Topic<ForegroundServiceRequest>("foreground-service.start-requested")

    /** Release a claim. Payload: the owner id. Handled by `foreground-service`. */
    val FOREGROUND_SERVICE_STOP_REQUESTED = Topic<String>("foreground-service.stop-requested")

    /**
     * A request was acted on: the service is foreground and showing the owner's notification.
     * The payload names the notification (id, title, text) and any worker service started
     * for it, so the event log shows what the user is actually looking at. Sent after each
     * request that changed what is shown or asked for a launch.
     */
    val FOREGROUND_SERVICE_STARTED = Topic<ForegroundServiceStarted>("foreground-service.started")

    /** The claim was released. Payload: owner id. */
    val FOREGROUND_SERVICE_STOPPED = Topic<String>("foreground-service.stopped")

    /**
     * Android refused to run the service (app not allowed to start it from the
     * background, missing permission for its type, ...). Payload: owner id.
     * The claim is dropped; the owner decides what to tell the user.
     */
    val FOREGROUND_SERVICE_REFUSED = Topic<String>("foreground-service.refused")

    // ── App foreground (published by capabilities/app-foreground) ────────────
    //
    // Retained: unlike a one-shot event, "is the app foreground right now" is
    // exactly the kind of durable state a late-attaching reader needs the
    // CURRENT answer to, not just future transitions — the same reasoning
    // ALARM_RINGING's retained flag already documents. Unlike that topic's
    // cold-start caveat, there's no false-negative risk here: before the
    // first activity ever starts, "not foreground" is the correct answer,
    // not a stale one, so `getLast(...) ?: false` is safe from process start.

    /** Payload: true the instant the started-activity count leaves 0, false the instant it returns to 0. */
    val APP_FOREGROUND_CHANGED = Topic<Boolean>("app.foreground-changed", retained = true)

    // ── Current-task dispatch (published by task-list-screen) ────────────────
    //
    // REPLACES 30+ direct writes to `TaskViewModel._currentTask` scattered
    // across every delegate in task-list-screen (bubble-tap, timer-lifecycle,
    // call-switch, scheduler, notice-state-machine, interrupt) — the exact
    // same shape of problem [TIMER_RUNNING_CHANGED] already fixed for the
    // three `BubbleEventBus` flags. "Which task is currently dispatched" is
    // the single most load-bearing fact in the app — the scheduler's own
    // context-switch — so it gets the same treatment: one owning object
    // (`CurrentTaskOwner`, in task-list-screen) is the only thing allowed to
    // change it, and every change is announced here instead of being poked
    // directly by whichever delegate happens to want a different task running.
    //
    // Payload is deliberately NOT the full `Task` entity: `Task` is a Room
    // `@Entity` (androidx import), and kernel Topics must never carry an
    // Android type (see NOTIFICATION_CANCEL_REQUESTED's note on the same
    // rule). Only the fields a cross-capability subscriber could plausibly
    // need are carried, same pattern as [AlarmRingingEvent].
    //
    // NOT retained, matching [TIMER_RUNNING_CHANGED] exactly: a late
    // subscriber mirrors it via its own [LatestValue] the same way
    // `TaskViewModel.timerState` already does, rather than depending on bus
    // retention.
    //
    // Published only on an actual identity change (a different task id, or a
    // transition to/from no task) — NOT on every field refresh of the task
    // that's already current (e.g. the once-a-second remaining-time tick).
    // That distinction is enforced once, inside `CurrentTaskOwner`, so no
    // call site has to reason about it — see its KDoc.
    val CURRENT_TASK_CHANGED = Topic<CurrentTaskState>("scheduler.current-task-changed")

    // ── Task selection (answered by task-list-screen, which owns the current task) ─
    //
    // "Make this task the current one." Does exactly what tapping the task's row does
    // (`TaskViewModel.setCurrentTask`): pauses whatever is running so its remaining time is
    // saved, seats the task on the timer card, reopens a hand-closed card and remembers the
    // selection. It never STARTS a timer. Silently ignored when the task is gone, finished,
    // asleep or queued behind a semaphore: a hidden task must not become current. Used by
    // task-wake for preempt and return; anything else that wants "show me this task" can
    // publish it too.
    val TASK_SELECT_REQUESTED = Topic<TaskSelectRequest>("scheduler.task-select-requested")

    // ── Timer control (answered by task-list-screen, which owns the timer) ───
    //
    // The timer — start, pause, run-time credit, the alarm, expiry — has ONE owner:
    // task-list-screen's timer. Any other capability that wants it to run or stop (the
    // phone-call switch, the hover bubble) ASKS with these and never touches tasks, the
    // database or alarms itself. They are answered for the whole life of the process, with or
    // without a screen (6.68.0): see `TimerOwnerHost`.
    //
    //   timer.start-requested — what the Start button does: starts / resumes the CURRENT
    //                           task's timer. A no-op when nothing is current or it already runs.
    //   timer.pause-requested — what the Pause button does: pauses the running timer, saving its
    //                           time and crediting the run. A no-op when nothing runs. (Not
    //                           `alarm.timer-pause-requested`: that one is a command to the alarm
    //                           capability to cancel its scheduled alarm.)
    //   timer.state-requested — a QUESTION: what is current and is its timer running? Answered
    //                           at once, from memory. Use it to decide what to ask for next.
    //
    // To change WHICH task is current, use [TASK_SELECT_REQUESTED] (it never starts a timer).
    val TIMER_START_REQUESTED = Topic<Unit>("timer.start-requested")
    val TIMER_PAUSE_REQUESTED = Topic<Unit>("timer.pause-requested")
    val TIMER_STATE_REQUESTED = RequestTopic<Unit, TimerStateSnapshot>("timer.state-requested")

    // ── The card above the list (timer-card) ─────────────────────────────────
    //
    // ONE card sits above the task list and is, in turn, the running timer, an expired alarm,
    // or a scheduled wake asking to preempt. Whoever owns that state describes the card; the
    // `timer-card` capability is the only thing that draws it. Nothing else touches its views.
    //
    //   publisher ──card.show──▶ timer-card ──(draws it)──▶ screen
    //   publisher ◀─card.action── timer-card ◀──(a button was pressed)
    //
    // Several cards can be waiting at once; the highest [CardSpec.priority] is on screen, the
    // others wait behind it (an expired alarm over a wake over the timer). A card is replaced by
    // publishing the same id again and removed with [CARD_HIDE]. A button marked
    // [CardButton.closeOnPress] removes its card from the screen the instant it is pressed, so a
    // card can never stay up because an answer was slow or lost; the press is still delivered.

    /** publisher → timer-card: put this card up, or replace the card with the same id. */
    val CARD_SHOW = Topic<CardSpec>("card.show")

    /** publisher → timer-card: take the card with this id away (payload: the card id). */
    val CARD_HIDE = Topic<String>("card.hide")

    /** timer-card → publisher: a button of this card was pressed (or held — see [CardAction.long]). */
    val CARD_ACTION = Topic<CardAction>("card.action")

    /**
     * task-list-screen → timer-card: the person hid (true) or reopened (false) the TIMER card by
     * hand. Only a card of kind [CardKind.TIMER] obeys it — an expired alarm and a wake card are
     * always shown. Retained, so the card is right the moment it first draws.
     */
    val CARD_USER_HIDE = Topic<Boolean>("card.user-hide", retained = true)

    // ── Scheduled wake (task-wake) ───────────────────────────────────────────
    //
    // The wake icon lives on the task card (task-list-screen), the wake itself lives in
    // task-wake; these topics are the whole conversation between them. task-list-screen
    // never reads the wake table and task-wake never touches a card.

    /** task-list-screen → task-wake: the wake icon on this task's card was tapped (payload: task id). */
    val WAKE_EDIT_REQUESTED = Topic<String>("wake.edit-requested")

    /** task-list-screen → task-wake: the wake icon was held — show the wake's state (payload: task id). */
    val WAKE_STATE_REQUESTED = Topic<String>("wake.state-requested")

    /**
     * task-wake → task-list-screen: ids of the tasks whose wake is armed or waiting for an answer.
     * Their icon blinks. Retained so a screen that opens later still gets the current set.
     */
    val WAKE_ARMED_CHANGED = Topic<Set<String>>("wake.armed-changed", retained = true)

    /** task-wake → sound, vibration: ring this wake PROFILE (DEFAULT / NOTIFICATION / ALARM / CUSTOM). */
    val WAKE_ALERT_REQUESTED = Topic<String>("wake.alert-requested")

    /** task-wake → sound, vibration: the preempt card was answered — stop ringing. */
    val WAKE_ALERT_STOP_REQUESTED = Topic<Unit>("wake.alert-stop-requested")

    /** task edit screen → task-wake: this task's wake profile was chosen (saved with the task). */
    val WAKE_PROFILE_SET = Topic<WakeProfileSet>("wake.profile-set")

    /** task edit screen → task-wake: which wake profile does this task have? (task id → profile) */
    val WAKE_PROFILE_QUERY = RequestTopic<String, String>("wake.profile-query")

    // ── Class wake (a deadline / realtime task became runnable) ──────────────
    //
    // The scheduled wake above is something a person ARMED. A class wake is the scheduler's own:
    // a task of the deadline or realtime class became runnable by itself — its sleep ran out, a
    // semaphore slot was handed to it, its realtime window opened, or a new deadline period began.
    // Whoever knows that publishes it; task-wake is the one subscriber that decides whether it may
    // preempt the current task (Linux wakeup-preemption rules) and, if so, raises the same preempt
    // card and alert a scheduled wake does.
    //
    //   task-storage ──class-task-woke──▶ task-wake     (sleep expired, slot freed)
    //   task-wake    ──class-task-woke──▶ task-wake     (its own AlarmManager entry: RT window, DL period)
    //
    // Only visible tasks can wake: asleep, finished, queued behind a semaphore or hidden by a
    // sleeping group are not runnable, so they never preempt (a run queue holds runnable tasks only).

    /** task-storage / task-wake → task-wake: this deadline or realtime task just became runnable. */
    val CLASS_TASK_WOKE = Topic<ClassWake>("scheduler.class-task-woke")

    // ── Class END: the other endpoint of the interval ─────────────────────────
    //
    // A deadline / realtime task is runnable on an interval [woke, closed]: `class-task-woke` is its left endpoint (the window
    // opens, the period starts), `class-task-closed` its right one (the window closes, the budget is spent). Same shape, same
    // direction, mirrored causes:
    //
    //   RT_WINDOW_OPENED  ↔  RT_WINDOW_CLOSED
    //   DL_PERIOD_STARTED ↔  DL_BUDGET_SPENT
    //
    //   task-wake ──class-task-closed──▶ task-wake   (its own AlarmManager entry, a re-plan, the app coming to the front)
    //
    // Only what is RUNNING can close: the instant is known from the running task (a window's closing, run start + budget left),
    // so a task that is not running never announces one.

    /** task-wake → task-wake: this deadline / realtime task's window just closed, or its budget was just spent, while it ran. */
    val CLASS_TASK_CLOSED = Topic<ClassClose>("scheduler.class-task-closed")
}

/**
 * Payload for [Topics.CURRENT_TASK_CHANGED].
 *
 * [taskId] null means nothing is currently dispatched (timer card hidden /
 * nothing selected) — the scheduler equivalent of the idle task.
 */
data class CurrentTaskState(
    val taskId: String? = null,
    val taskName: String? = null,
    val isRunning: Boolean = false,
    /**
     * Which placement the task is current THROUGH: a symlink or a hardlink door, null for the
     * task's own real position. Lets a subscriber that wants to come back to this task later
     * (task-wake's return) ask for the same placement in [TaskSelectRequest].
     */
    val symlinkId: String? = null,
    val membershipId: String? = null,
    /** "A" / "B" when the dispatched task holds an interrupt slot, else null. */
    val interruptSlot: String? = null,
)

/** What a card looks like: picks the template. All three keep the look the app has always had. */
enum class CardKind {
    /** The running / paused timer: name, countdown, status strip, Next · Start/Pause · INT. */
    TIMER,
    /** An expired timer: red, elapsed count-up, one Stop button. */
    ALARM,
    /** A scheduled wake asking to preempt: red, two buttons. */
    WAKE,
}

/** Stacking order of cards: the highest [CardSpec.priority] is the one on screen. */
object CardPriority {
    const val TIMER = 100
    const val WAKE  = 200
    const val ALARM = 300
}

/** The few button colours the cards use, by meaning — the card maps them to its own palette. */
enum class CardTint { GREEN, YELLOW, RED }

/** What a segment of the card's 7-segment status strip can report. Fixed priority order (QUOTA outermost). */
enum class StripState { QUOTA, DELAY, WAIT }

/**
 * The status strip: [states] are the active ones (empty = neutral track); with two or more the
 * colours ping-pong across the 7 segments. [blinkSegment] (0–6, or -1 for none) is the one
 * segment that blinks for quota overage, [blinkFast] switching it to the fast rate.
 */
data class CardStrip(
    val states: List<StripState> = emptyList(),
    val blinkSegment: Int = -1,
    val blinkFast: Boolean = false,
)

/**
 * One button of a card. [id] comes back in [CardAction]. [tint] colours a filled button,
 * [textColorHex] the label of the INT button. [longPressId], when set, is sent as the button id
 * (with [CardAction.long]) when the button is held. [closeOnPress] removes the card at once.
 */
data class CardButton(
    val id: String,
    val label: String,
    val enabled: Boolean = true,
    val tint: CardTint? = null,
    val textColorHex: String? = null,
    val longPressId: String? = null,
    val closeOnPress: Boolean = false,
)

/**
 * A card, as its owner describes it.
 *
 *  • [clockEpochMs] — TIMER: the instant the countdown reaches zero (the card counts down by
 *    itself, once a second, with no further traffic); 0 = no running countdown, show [clockText].
 *    ALARM: the instant the alarm expired (the card counts up from it). WAKE: unused.
 *  • [buttons] — TIMER: exactly Next, Start/Pause, INT (in that order). ALARM: Stop.
 *    WAKE: Dismiss, then Preempt / Select.
 *  • [ignoresUserHide] — shown even when the person hid the timer card by hand.
 */
data class CardSpec(
    val id: String,
    val kind: CardKind,
    val priority: Int,
    val title: String,
    val subtitle: String = "",
    val clockEpochMs: Long = 0L,
    val clockText: String = "",
    val strip: CardStrip = CardStrip(),
    val buttons: List<CardButton> = emptyList(),
    val ignoresUserHide: Boolean = false,
)

/** Payload for [Topics.CARD_ACTION]: [buttonId] of card [cardId]; [long] when it was held. */
data class CardAction(val cardId: String, val buttonId: String, val long: Boolean = false)

/**
 * Payload for [Topics.TASK_SELECT_REQUESTED]. Names the task one of three ways:
 *  - [taskId] (with [symlinkId] / [membershipId] to pick the placement; both null = the real one);
 *  - [interruptSlot] — whichever task holds that INT slot ("A" / "B"); the owner resolves which;
 *  - [none] — select NOTHING: pause the running task and close the card.
 * A task that is gone, finished, asleep or queued is silently ignored.
 *
 * With [locate] the named task may be a GROUP or a leaf sitting in a closed group: the owner makes it visible on the
 * tab in use (opens the groups it needs), selects a leaf for a group, and puts the groups back when the selected
 * task stops being the current one. Without it, the named task is selected as is.
 */
data class TaskSelectRequest(
    val taskId: String? = null,
    val symlinkId: String? = null,
    val membershipId: String? = null,
    /** Shown as a toast once the task is selected (e.g. "Returned to …"). "{task}" becomes the task's name. Null = no toast. */
    val message: String? = null,
    val interruptSlot: String? = null,
    val none: Boolean = false,
    val locate: Boolean = false,
)

/**
 * Answer to [Topics.TIMER_STATE_REQUESTED]: what is current and whether its timer is running.
 * [interruptSlot] is "A" / "B" when the current task holds that INT slot, else null — which is how a
 * requester asks "is the call task the current one" without knowing anything about tasks.
 */
data class TimerStateSnapshot(
    val taskId: String? = null,
    val taskName: String? = null,
    val symlinkId: String? = null,
    val membershipId: String? = null,
    val running: Boolean = false,
    val interruptSlot: String? = null,
    /**
     * Wall-clock epoch ms at which the CURRENT run began (the last Start / Resume), 0 when nothing runs.
     * Run time is credited to the deadline budget when the run ends, so while it runs this is what tells a
     * requester when the budget will be spent: `runStartEpochMs + remaining budget at the start`.
     */
    val runStartEpochMs: Long = 0L,
)

/** Why a deadline / realtime task became runnable — see [Topics.CLASS_TASK_WOKE]. */
enum class ClassWakeCause {
    /** Its own sleep (or its group's) ran out. */
    SLEEP_EXPIRED,
    /** A group semaphore handed it a slot after it had been queued. */
    SLOT_FREED,
    /** Its realtime activation window opened. */
    RT_WINDOW_OPENED,
    /** A new deadline period began: the budget is replenished and the task holds deadline priority again. */
    DL_PERIOD_STARTED,
}

/**
 * Payload for [Topics.CLASS_TASK_WOKE]. [atEpochMs] is the instant of the transition itself (the
 * window's opening, the period's start, the wake), not of publishing; with [cause] and [taskId] it
 * names one wake "episode", so a dismissed card is not asked again for the same one.
 */
data class ClassWake(val taskId: String, val cause: ClassWakeCause, val atEpochMs: Long)

/** Why a deadline / realtime task stopped being runnable at its own instant — the mirror of [ClassWakeCause]. See [Topics.CLASS_TASK_CLOSED]. */
enum class ClassCloseCause {
    /** Its realtime activation window closed (mirror of [ClassWakeCause.RT_WINDOW_OPENED]). */
    RT_WINDOW_CLOSED,
    /** Its deadline runtime budget was used up (mirror of [ClassWakeCause.DL_PERIOD_STARTED]). */
    DL_BUDGET_SPENT,
}

/**
 * Payload for [Topics.CLASS_TASK_CLOSED]. [atEpochMs] is the instant of the closing itself, not of publishing; with [cause]
 * and [taskId] it names one end "episode", so an answered card is not asked again for the same one. [taskId] is the
 * deadline / realtime task (or group) that closed, not the running leaf inside it.
 */
data class ClassClose(val taskId: String, val cause: ClassCloseCause, val atEpochMs: Long)

/** Payload for [Topics.WAKE_PROFILE_SET]. [profile] is DEFAULT / NOTIFICATION / ALARM / CUSTOM. */
data class WakeProfileSet(val taskId: String, val profile: String)

/** Coarse state of the sync feature — see [Topics.SYNC_STATUS_CHANGED]. */
enum class SyncPhase { DISABLED, IDLE, SYNCING, OK, ERROR }

/** Payload for [Topics.SYNC_STATUS_CHANGED]. [message] is set for [SyncPhase.ERROR]. */
data class SyncStatus(val phase: SyncPhase = SyncPhase.DISABLED, val message: String? = null)

/**
 * Payload for [Topics.SYNC_DEVICE_EXCHANGED]. [clockOffsetMs] is the other
 * phone's clock minus this one's.
 */
data class SyncDeviceExchanged(
    val device: String,
    val filesSent: Int,
    val filesReceived: Int,
    val bytesSent: Long,
    val bytesReceived: Long,
    val filesDeleted: Int,
    val clockOffsetMs: Long,
)

/** Payload for [Topics.SYNC_LOCAL_PUBLISHED]. */
data class SyncLocalPublished(val changes: Int, val bytes: Long)

/**
 * Payload for [Topics.SYNC_REMOTE_APPLIED].
 *
 * [source] is "sync" or "restore". [tables] names the tables that actually
 * changed, so a subscriber can ignore what does not concern it.
 */
data class SyncRemoteApplied(val source: String, val changes: Int, val tables: List<String>)

/** How a backup is brought in — see [Topics.BACKUP_RESTORE_REQUESTED]. */
enum class RestoreMode {
    /** Add what the backup has and this device lacks. Never changes or removes anything. */
    MERGE,
    /** Make the data equal to the backup: add, overwrite and remove. Travels to every synced member. */
    REPLACE,
}

/** Payload for [Topics.BACKUP_RESTORE_REQUESTED]. [databasePath] is a private, temporary SQLite file. */
data class BackupRestoreRequest(val databasePath: String, val mode: RestoreMode)

/** Payload for [Topics.BACKUP_RESTORE_FINISHED]. */
data class BackupRestoreResult(
    val ok: Boolean,
    val message: String,
    val added: Int = 0,
    val updated: Int = 0,
    val removed: Int = 0,
)

/** Which short, built-in UI cue to play — see [Topics.SOUND_CUE_REQUESTED]. */
enum class SoundCue { EXECUTE, WAIT }

data class AlarmTimerStartRequest(
    val taskName: String,
    val remainingSecs: Long,
    val taskType: String = "DEFAULT",
    val alarmSecs: Long = remainingSecs,
)

data class AlarmTimerExpireRequest(val taskName: String, val taskType: String = "DEFAULT")

/** Why the app is asked to restore what the system forgot — see [Topics.SYSTEM_RESTORE_REQUESTED]. */
/**
 * Payload for [Topics.ACCESSIBILITY_BUBBLE_WANTED]: the call logic's whole wish for the hover bubble.
 *
 * @param wanted           A call is on, the bubble is switched on. `accessibility` still hides it while the keyboard is
 *                         up, this app is in front, the app list does not allow the app in front, or calibration is open.
 * @param switchOn         The dot colour: true = green (call switching is on), false = blue (off). Since v6.84.0 it is
 *                         the saved call-switch mode, no longer "the call task is running".
 * @param onlyApps         Show only over these packages; empty = every app.
 */
data class BubbleWanted(
    val wanted: Boolean,
    val switchOn: Boolean = true,
    val onlyApps: Set<String> = emptySet(),
)

enum class RestoreReason {
    /** The phone booted and the user unlocked it for the first time (`BOOT_COMPLETED`, or a vendor quick-boot). */
    BOOT,

    /** The app was updated (`MY_PACKAGE_REPLACED`): an update removes every alarm the app had set. */
    APP_UPDATED,

    /** The app process started with no screen asking for it (an alarm, the call bubble service, a boot that skipped the broadcast). */
    PROCESS_START,
}

/**
 * The request behind [Topics.SYSTEM_RESTORE_REQUESTED].
 *
 * [nowEpochMs] is the wall-clock time the restore began, the same for every participant. [isMissed] is the one
 * app-wide rule for "this was due while nothing was running": more than [MISSED_AFTER_MS] ago. A missed item is
 * announced silently and waits for the app to be opened; one that is later than due by less than that rings as normal.
 */
data class RestoreRequest(val reason: RestoreReason, val nowEpochMs: Long) {

    fun isMissed(dueEpochMs: Long): Boolean = nowEpochMs - dueEpochMs > MISSED_AFTER_MS

    companion object {
        /** More than this late = missed (2 minutes). Used by wakes and timers alike. */
        const val MISSED_AFTER_MS = 120_000L
    }
}

/** How loudly a notification's channel interrupts. Mapped to the platform's importance by `notification`. */
enum class NotificationImportance { MIN, LOW, DEFAULT, HIGH }

/** Which small icon to use. The drawables live in `notification`; requesters never name a resource. */
enum class NotificationIconKind { TIMER, CALL, SYNC, ALARM }

/**
 * Everything needed to show one notification, as plain data (see
 * [Topics.NOTIFICATION_POST_REQUESTED]). [channelId] is created on first use
 * by `notification`; keep an id stable once shipped, because users' per-channel
 * settings are stored against it.
 */
data class NotificationContent(
    val id: Int,
    val channelId: String,
    val channelName: String,
    val importance: NotificationImportance,
    val title: String,
    val text: String = "",
    val icon: NotificationIconKind,
    /** Cannot be swiped away. */
    val ongoing: Boolean = true,
    /** Removed when tapped. */
    val autoCancel: Boolean = false,
    /** Tapping it opens the app's main screen. */
    val opensApp: Boolean = false,
    /** No sound, vibration or heads-up even if the channel would allow it. */
    val silent: Boolean = false,
    /** Whether the launcher icon shows a badge for it. Only applied when the channel is first created. */
    val showBadge: Boolean = false,
    /** When set, shows a live chronometer based on this epoch-millis time (see [chronometerCountDown]). */
    val chronometerEpochMs: Long? = null,
    /** true: counts DOWN to [chronometerEpochMs]; false: counts UP from it. */
    val chronometerCountDown: Boolean = false,
    /** Marks it as an alarm to the system (affects Do Not Disturb and ranking). */
    val alarmCategory: Boolean = false,
    /** Shown in full on the lock screen. */
    val publicOnLockScreen: Boolean = false,
    /** Shown in the channel's settings screen. Only applied when the channel is first created. */
    val channelDescription: String? = null,
    /**
     * true: the channel keeps the system's default sound and vibration (a banner that makes a noise).
     * false: the channel is silent — sound and vibration are played by the `sound` / `vibration`
     * capabilities, never by a notification channel. Only applied when the channel is first created.
     */
    val channelAudible: Boolean = false,
    /** One button that fires a broadcast. */
    val action: NotificationAction? = null,
    /** Screen to take over the display with (needs the full-screen-intent permission to be honoured). */
    val fullScreen: NotificationActivityTarget? = null,
)

/** A notification button that sends a broadcast to [receiverClassName] (a class of this app) with [intentAction]. */
data class NotificationAction(
    val label: String,
    val receiverClassName: String,
    val intentAction: String,
    val requestCode: Int,
)

/** An Activity of this app, named by class, opened with string extras — by name so no Android type crosses the bus. */
data class NotificationActivityTarget(
    val className: String,
    val stringExtras: Map<String, String> = emptyMap(),
    val requestCode: Int,
)

/** Payload of [Topics.FOREGROUND_SERVICE_STARTED]: which claim is now showing which notification. */
data class ForegroundServiceStarted(
    val ownerId: String,
    val notificationId: Int,
    val title: String,
    val text: String,
    /** Services started for this claim right after it showed, as "ClassName/action". */
    val launched: List<String> = emptyList(),
)

/** Which foreground-service type a claim needs; the host service declares all of them. */
enum class ForegroundServiceType { DATA_SYNC, CONNECTED_DEVICE, SPECIAL_USE }

/**
 * A plain (non-foreground) Service of this app, named by class, to start with [action] — see
 * [ForegroundServiceRequest.launch].
 */
data class ServiceLaunch(val className: String, val action: String)

/**
 * One feature's claim on the foreground service — see [Topics.FOREGROUND_SERVICE_START_REQUESTED].
 *
 * [launch], when set, asks `foreground-service` to start that service as soon as the claim is
 * showing. This is how work that must start from the background (a call arriving, an alarm
 * firing) is begun: the claim makes the process foreground FIRST, then the worker service starts
 * inside it, so Android's background-start rules never apply to the worker. Every request's
 * launch runs once, in the order requested.
 */
data class ForegroundServiceRequest(
    val ownerId: String,
    val type: ForegroundServiceType,
    val content: NotificationContent,
    val launch: ServiceLaunch? = null,
)

data class AlarmDelayStartRequest(val taskName: String, val delaySecs: Long)

/**
 * Payload for [Topics.ALARM_RINGING].
 *
 * Carries [taskType] (not just the task name) because the two real
 * subscribers this topic exists for — `sound` and `vibration` — need it to
 * pick the right ALARM/NOTIFICATION/CUSTOM preference profile, exactly like
 * [AlarmTimerExpireRequest] already does for the same reason.
 */
data class AlarmRingingEvent(
    val taskName: String,
    val taskType: String = "DEFAULT",
    /**
     * True when this phone shows the expired alarm but must not make a sound
     * or vibrate, because another phone is the one ringing (multi-device sync
     * "Handover" mode). Sound and vibration skip silent events; everything
     * else (notification, stop, overrun) behaves exactly as for a ringing alarm.
     */
    val silent: Boolean = false,
)
