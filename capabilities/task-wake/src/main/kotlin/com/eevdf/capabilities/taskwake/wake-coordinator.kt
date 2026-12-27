package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.ForegroundClaimResult
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.ForegroundUserPrefs
import com.eevdf.capabilities.settingsstorage.contract.NotificationPrefs
import com.eevdf.capabilities.settingsstorage.contract.WakePrefs
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskRepository
import com.eevdf.capabilities.taskstorage.TaskTimerState
import com.eevdf.capabilities.taskstorage.timerState
import com.eevdf.capabilities.taskstorage.TaskWake
import com.eevdf.capabilities.taskstorage.TaskWakeDao
import com.eevdf.capabilities.taskstorage.WakeReturn
import com.eevdf.capabilities.taskstorage.scheduling.RtScheduler
import com.eevdf.kernel.eventbus.CardAction
import com.eevdf.kernel.eventbus.CardButton
import com.eevdf.kernel.eventbus.CardKind
import com.eevdf.kernel.eventbus.CardPriority
import com.eevdf.kernel.eventbus.CardSpec
import com.eevdf.kernel.eventbus.CardTint
import com.eevdf.kernel.eventbus.ClassClose
import com.eevdf.kernel.eventbus.ClassCloseCause
import com.eevdf.kernel.eventbus.ClassWake
import com.eevdf.kernel.eventbus.ClassWakeCause
import com.eevdf.kernel.eventbus.CurrentTaskState
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.toSyncRemoteApplied
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.RestoreRequest
import com.eevdf.kernel.eventbus.TaskSelectRequest
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The brain of the scheduled wake — and this capability's ONLY bus wiring.
 *
 * It talks to the rest of the app exclusively through topics (see the KDoc of each in
 * `Topics`): it LISTENS to which task is current and whether the app is on screen, to the
 * wake icon being tapped or held, to the preempt card's buttons, and to the edit screen's
 * profile choice; it ANSWERS the profile query; and it ASKS for things by publishing —
 * "show this card", "select this task", "ring this profile", "these tasks have an armed wake".
 * Nothing in task-list-screen, the edit screen, sound or vibration calls it, and it calls
 * none of them.
 *
 * What a wake does, end to end:
 *
 *   arm      — a row in `task_wake` (+ an AlarmManager entry, [WakeScheduler]).
 *   due      — the alarm fires (or the app is opened / the running task changes): the wake
 *              compares its task with the CURRENT task's class and priority.
 *                 nothing current, or the wake may preempt it → the preempt card is shown, in the
 *                       timer card's place (published as `card.show`, like an expired alarm)
 *                 the current task has a higher class or priority → keep waiting, look again
 *                                                                when the current task changes
 *                 the wake task is already current          → cleared, nothing to ask
 *   answer   — the card's buttons arrive as `card.action`. Preempt: the current task is
 *              remembered (return stack) and the wake task is SELECTED — never started; the
 *              person starts it. Select (nothing was current): just selects. Dismiss: cleared.
 *   return   — when the wake task ends (it stops being current and nothing replaced it) the
 *              remembered task is selected again, paused, through the same placement — what
 *              INT-A's "back" does. If the person picks another task meanwhile, the pending
 *              return is dropped: they took control.
 *
 * A wake is one-shot and device-local (see [TaskWake], `SyncSchema`).
 *
 * All state changes run under one lock ([WakeState.lock]): bus handlers, receivers and the host activity can
 * call in concurrently.
 *
 * Since 7.43.0 the work is split by responsibility into `scheduled/`, `class-wake/`, `class-end/` and `alert/`; this file is
 * their entry: it subscribes, receives the OS and the activities, and hands each call to the folder that owns it through its switch file.
 */
class WakeCoordinator(
    private val appContext: Context,
    private val bus: EventBus,
    private val repository: TaskRepository,
    private val dao: TaskWakeDao,
    net: CoreRouter,
) {
    private val s = WakeState(appContext, bus, repository, dao, net)
    private val scheduled get() = s.scheduled
    private val classWake get() = s.classWake
    private val classEnd get() = s.classEnd
    private val alert get() = s.alert
    /** The coordinator is in the top folder: its sends leave straight through the router (7.51.0). */
    private val port = s.net.port(Node("task-wake", "wake-coordinator.kt"))

    /** Hears Settings ▸ core ▸ rules change (SharedPreferences keeps listeners weakly, so it is held here). */
    private val wakeSettingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> classWake.onWakeSettingsChanged() }

    init {
        s.scheduled = createScheduledWakes(s)
        s.classWake = createClassWakes(s)
        s.classEnd = createClassEnds(s)
        s.alert = createAlertWakes(s)

        bus.subscribe(Topics.CURRENT_TASK_CHANGED, WakeIds.CAPABILITY_ID) { scheduled.onCurrentChanged(it) }
        val screen = Address("task-wake", "screen.changed")
        s.net.serve(screen, "wake-coordinator.kt", EndpointHandler<Fields, Unit> { fields ->
            if (s.screenChanged(fields.sequence ?: 0L, fields.boolean("on"))) { scheduled.followTable(); classEnd.announceEnds(); s.evaluate(); classWake.replan() }
        })
        s.net.subscribe(Multicasts.SCREEN_CHANGED, screen)
        bus.subscribe(Topics.WAKE_EDIT_REQUESTED, WakeIds.CAPABILITY_ID)  { port.tellAlert(AlertCalls.OPEN_PROMPT, "task" to it) }
        bus.subscribe(Topics.WAKE_STATE_REQUESTED, WakeIds.CAPABILITY_ID) { port.tellAlert(AlertCalls.OPEN_STATE, "task" to it) }
        bus.subscribe(Topics.WAKE_PROFILE_SET, WakeIds.CAPABILITY_ID) { scheduled.setProfile(it.taskId, it.profile) }
        bus.subscribe(Topics.CARD_ACTION, WakeIds.CAPABILITY_ID) { action -> onCardAction(action) }
        // The timer started, paused or moved to another task: what is running (and so which end could come) has changed.
        // Bus v2 (7.68.0): heard as a multicast. A hint: onRunStateMaybeChanged asks the owner for the truth (`timer.read`) every time, so a
        // missed copy (`fields.missedCopies`) needs nothing more than the next one, or the next question.
        val timerChanged = Address("task-wake", "timer.changed")
        s.net.serve(timerChanged, "wake-coordinator.kt", EndpointHandler<Fields, Unit> { _ -> classEnd.onRunStateMaybeChanged() })
        s.net.subscribe(Multicasts.TIMER_RUNNING_CHANGED, timerChanged)
        WakePrefs.registerChangeListener(appContext, wakeSettingsListener)
        bus.subscribe(Topics.CLASS_TASK_WOKE, WakeIds.CAPABILITY_ID) { classWake.onClassWoke(it) }
        // Off the bus's thread: it asks the timer's owner what runs (up to CURRENT_WAIT_MS), and a handler must end inside the bus's 5 s.
        bus.subscribe(Topics.CLASS_TASK_CLOSED, WakeIds.CAPABILITY_ID) { ev -> s.scope.launch { classEnd.onClassClosed(ev) } }
        // Tasks were saved: the next class wake is planned again, once for a burst of saves.
        val taskChanged = Address("task-wake", "task.changed")
        s.net.serve(taskChanged, "wake-coordinator.kt", EndpointHandler<Fields, Unit> { _ -> classWake.requestReplan() })
        s.net.subscribe(Multicasts.TASK_CHANGED, taskChanged)
        bus.respondTo(Topics.WAKE_PROFILE_QUERY, WakeIds.CAPABILITY_ID) { taskId ->
            dao.get(taskId)?.profile ?: TaskWake.PROFILE_ALARM
        }

        // What the system forgot (a reboot, an update, a force-stop) is put back by the restore subscription below, which
        // `boot-receiver` triggers only while "Restore alarms after reboot" is on. A cold start itself no longer re-arms:
        // with that switch off, wakes are re-armed when the app is opened (the foreground subscription above).
        bus.subscribe(Topics.SYSTEM_RESTORE_REQUESTED, WakeIds.CAPABILITY_ID) { req -> onRestore(req) }

        // 7.70.2: a restored backup brought wakes back: set the future ones in AlarmManager and refresh the icons.
        val merged = Address("task-wake", "merged-data.changed")
        s.net.serve(merged, "wake-coordinator.kt", EndpointHandler<Fields, Unit> { fields ->
            val event = fields.toSyncRemoteApplied()
            if (event.source == "restore") classWake.requestReplan()
            // 7.78.0: a wake was set, moved or answered on another device. Off the bus's thread: a wake already due may ring at once.
            // Also after a report that was lost: it may have been about a wake.
            if (event.source == "restore" || fields.missedCopies > 0 || "task_wake" in event.tables) s.scope.launch { scheduled.followTable(); s.evaluate() }
        })
        s.net.subscribe(Multicasts.MERGED_DATA_CHANGED, merged)

        s.scope.launch { scheduled.publishArmed() }          // the wake icons need to know what is armed, whatever the switch says
    }

    // ── Entered by the OS ─────────────────────────────────────────────────────

    /** A wake's AlarmManager entry fired (the receiver is waiting for this to return). */
    suspend fun onWakeDue() = s.evaluate()

    /** The class-wake alarm fired for [targetMs]. */
    suspend fun onClassTransition(targetMs: Long) = classWake.onClassTransition(targetMs)

    /** Sets (or removes) the one AlarmManager entry for the soonest class transition. */
    suspend fun replan() = classWake.replan()

    /**
     * `boot-receiver` says the system may have forgotten our alarms (a boot after the first unlock, an update, or a process
     * start while "Restore alarms after reboot" is on). Idempotent: boot and process start often both arrive.
     *
     *  • Still-future wakes are put back into AlarmManager.
     *  • A wake more than 2 minutes late ([RestoreRequest.isMissed]) gets a silent "Missed wake" notice — never sound, vibration
     *    or a lock-screen page — unless the app is on screen (the card is the announcement then). It stays armed, so the
     *    preempt card shows, and rings once, when the app is opened.
     *  • A wake due but less late than that is not missed: it is rung as a normal wake.
     *  • The class-wake alarm is planned again, and one that came due meanwhile is caught up.
     *
     * Kept well inside the bus's 5 s limit: the evaluation (which may wait for the current task) has its own 3 s budget.
     */
    private suspend fun onRestore(req: RestoreRequest) {
        val (rearmed, missed) = scheduled.restoreScheduled(req)
        withTimeoutOrNull(WakeIds.EVALUATE_BUDGET_MS) { s.evaluate() }   // rings a wake that is due but not missed
        classWake.catchUpOrReplan()                                      // AlarmManager forgot the class-wake alarm too — and what came due meanwhile
        bus.publish(
            Topics.SYSTEM_RESTORE_REPORTED,
            "task-wake (${req.reason}): $rearmed wake(s) re-armed, $missed missed",
            WakeIds.CAPABILITY_ID,
        )
    }

    // ── Entered by the host activity ──────────────────────────────────────────

    /** What the prompt needs: the task's name and its current wake row (null when none). */
    data class PromptData(val taskName: String, val wake: TaskWake?)

    suspend fun promptData(taskId: String): PromptData? = scheduled.promptData(taskId)

    suspend fun arm(taskId: String, mode: String, targetEpochMs: Long) = scheduled.arm(taskId, mode, targetEpochMs)

    suspend fun disarm(taskId: String) = scheduled.disarm(taskId)

    /** The lines of the state popup, and whether there is a wake to cancel. */
    data class StateData(val taskName: String, val lines: List<String>, val canCancel: Boolean)

    suspend fun stateData(taskId: String): StateData? = scheduled.stateData(taskId)

    /** Preempt / Select on a scheduled wake's card: remember the current task, select the wake task — never start it. */
    suspend fun accept(taskId: String) = scheduled.accept(taskId)

    suspend fun dismiss(taskId: String) = scheduled.dismiss(taskId)

    /** A button of the card was pressed. Only the wake card's own presses matter here. */
    private suspend fun onCardAction(action: CardAction) {
        if (action.cardId != WakeIds.WAKE_CARD_ID) return
        answerShown(accepted = action.buttonId == WakeIds.BUTTON_PRIMARY)
    }

    /**
     * Answers whichever wake card is up — a class wake's or a scheduled wake's — with Preempt / Select
     * ([accepted] true) or Dismiss. Used by the card's buttons, the alert screen and the notification's button.
     */
    suspend fun answerShown(accepted: Boolean) {
        val slot = alert.slot() ?: return
        when (slot.kind) {
            WakeCard.CLASS_END -> if (accepted) { classEnd.refreshRunState(); classEnd.pauseEnd(slot.id) } else classEnd.dismissEnd(slot.id)      // Pause / Dismiss on an end card
            WakeCard.CLASS_WAKE -> if (accepted) classWake.acceptClass(slot.id) else classWake.dismissClass(slot.id)
            WakeCard.SCHEDULED -> if (accepted) accept(slot.id) else dismiss(slot.id)
        }
    }

    /** [answerShown] for a caller that may be gone before it finishes (an activity that closes at once). */
    fun answerShownAsync(accepted: Boolean) { s.scope.launch { answerShown(accepted) } }

    /** What the alert screen draws: the card that is up. */
    data class AlertData(val title: String, val subtitle: String, val pauseLabel: String? = null)

    fun alertData(): AlertData? = alert.current()?.let { AlertData(it.title, it.subtitle, if (alert.slot()?.kind == WakeCard.CLASS_END) "Yield" else null) }
}
