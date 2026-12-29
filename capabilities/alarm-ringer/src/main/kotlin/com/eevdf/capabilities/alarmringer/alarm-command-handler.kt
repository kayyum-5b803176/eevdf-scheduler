package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.NotificationPrefs
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.RestoreReason
import com.eevdf.kernel.eventbus.RestoreRequest
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import com.eevdf.kernel.network.toFields
import kotlinx.coroutines.withTimeoutOrNull
import com.eevdf.kernel.network.toAlarmTimerStartRequest
import com.eevdf.kernel.network.toAlarmDelayStartRequest
import com.eevdf.kernel.network.toAlarmTimerExpireRequest

/**
 * Subscribes to the 6 alarm command topics.
 *
 * The countdown / delay notification is NOT posted here or in the service any
 * more: it is a claim on the shared `foreground-service` capability, sent over
 * the bus with plain-data content ([ScreenSwitch.timer]). Starting a
 * timer sends the claim, pausing releases it, and a second start (or a delay
 * turning into a countdown) re-sends it, which updates the notification in
 * place. Every step is visible in the bus log as `foreground-service.*`.
 *
 * AlarmManager scheduling stays in `schedule/`; the expiry (ring decision, the expired notification as a claim) and the worker that
 * rings are in `ring/`; the notifications are built in `screen/`. Since 7.46.0 the commands below reach those folders as local
 * packets with flat [Fields] (`schedule/arm`, `ring/ring-now`, `screen/show-timer`, ...), each answered by that folder's own endpoint
 * file, so this file names none of their classes. A step that does not get through is logged here and in the bus log, and the
 * next steps still run, except that a timer whose alarm could not be armed is reported as failed. Restore (below) and the
 * excluded-app question still reach the folders through their switch files ([ScheduleSwitch], [RingSwitch], [ScreenSwitch], [DecideSwitch]).
 */
class AlarmCommandHandler(
    private val context: Context,
    private val bus: EventBus,
    private val net: CoreRouter,
    private val clock: Clock,
) {
    /** The timer claim a restore makes on `foreground-service`, over the network (7.38.0). */
    private val claims = ClaimLine(net, "alarm-command-handler.kt")

    /** This file's way to the folders of this capability: a packet from the top folder leaves with no switch of its own. */
    private val port = net.port(Node("alarm-ringer", "alarm-command-handler.kt"))

    init {
        // Each folder answers its own commands (7.46.0); the handler only sends.
        ScheduleSwitch.serve(context, net)
        RingSwitch.serve(context, bus, net, clock)
        ScreenSwitch.serve(net, clock)
        // Answers task-wake's "is an excluded app in front?": the same detector and Exclude App list an expired timer uses.
        // Any failure (no usage access, a failed read) is "no" — the banner then shows, as it does for the timer.
        net.serve(EXCLUDED_APP_IN_FRONT, "alarm-command-handler.kt", EndpointHandler<Unit, Boolean> { _ ->
            val pkg = try {
                DecideSwitch.foregroundPackage(context)
            } catch (e: Exception) {
                Log.w(TAG, "getForegroundPackage failed, treating as no match", e)
                null
            }
            NotificationPrefs.isAppExcluded(context, pkg)
        })
        net.serve(SCHEDULE_START, "alarm-command-handler.kt", EndpointHandler<Fields, Unit> { fields ->
            val req = fields.toAlarmTimerStartRequest()
            hideMissed()
            check(tell(SCHEDULE_ARM, Fields.of("task" to req.taskName, "secs" to req.alarmSecs, "type" to req.taskType))) {
                "the timer alarm for ${req.taskName} could not be armed"
            }
            tell(SCREEN_SHOW_TIMER, Fields.of("task" to req.taskName, "secs" to req.remainingSecs))
            Unit
        })
        net.serve(SCHEDULE_PAUSE, "alarm-command-handler.kt", EndpointHandler<Unit, Unit> { _ ->
            tell(RING_PAUSE)
            tell(SCREEN_HIDE_TIMER)
            Unit
        })
        net.serve(RING_EXPIRE, "alarm-command-handler.kt", EndpointHandler<Fields, Unit> { fields ->
            val req = fields.toAlarmTimerExpireRequest()
            // Release the countdown first, in the same main-thread step as the expired alarm's
            // claim below, so the expired notification becomes the foreground service's own at
            // once instead of first appearing as a second, plain notification and being updated.
            tell(SCREEN_HIDE_TIMER)
            // The in-app expiry — also the recovery that finishes a run which ran out while the app was closed — ends this
            // timer. A saved "Scheduled" left behind would be restored or announced as missed again at the next restore.
            tell(SCHEDULE_CANCEL_FOR, Fields.of("task" to req.taskName))
            hideMissed()
            tell(RING_NOW, Fields.of("task" to req.taskName, "type" to req.taskType))
            Unit
        })
        net.serve(RING_STOP, "alarm-command-handler.kt", EndpointHandler<Unit, Unit> { _ ->
            hideMissed()
            tell(RING_STOP_NOW)
            // Also when the worker service is not running (stopped before it started): the
            // notification is a claim, so let go of it here too. Safe if it is not held.
            tell(SCREEN_HIDE_EXPIRED)
            Unit
        })
        net.serve(SCHEDULE_CANCEL, "alarm-command-handler.kt", EndpointHandler<Unit, Unit> { _ ->
            tell(RING_CANCEL_SCHEDULED)
            Unit
        })
        net.serve(SCHEDULE_DELAY_START, "alarm-command-handler.kt", EndpointHandler<Fields, Unit> { fields ->
            val req = fields.toAlarmDelayStartRequest()
            tell(SCREEN_SHOW_DELAY, Fields.of("task" to req.taskName, "secs" to req.delaySecs))
            Unit
        })
        // boot-receiver: the system may have forgotten the timer alarm (a boot after the first unlock, an app update, a
        // force-stop). The saved AlarmState is rebuilt into AlarmManager. Idempotent; kept inside the bus's 5 s limit.
        bus.subscribe(Topics.SYSTEM_RESTORE_REQUESTED, CAPABILITY_ID) { req -> onRestore(req) }
        net.serve(SERVICE_CLAIM, "alarm-command-handler.kt", EndpointHandler<Fields, Unit> { fields ->
            val refused = fields.string("state") == "refused"
            when (fields.string("owner").takeIf { refused }) {
                // Android refused to keep the countdown alive in the background. The timer and its
                // AlarmManager alarm are unaffected; only the ongoing notification is missing.
                ScreenSwitch.TIMER_OWNER ->
                    Log.w(TAG, "Countdown notification refused by Android (service-claim.changed)")
                // The expired alarm could not be shown or its worker started. Do not leave the
                // "already ringing" guard set or the wake lock held; a later expiry must still ring.
                ScreenSwitch.EXPIRE_OWNER -> {
                    Log.e(TAG, "Expired alarm refused by Android (service-claim.changed)")
                    tell(RING_ABANDON)
                }
            }
            Unit
        })
        net.subscribe(Multicasts.SERVICE_CLAIM_CHANGED, SERVICE_CLAIM)
    }

    private suspend fun claimTimerNotification(content: NotificationContent) {
        claims.start(
            ForegroundServiceRequest(
                ownerId = ScreenSwitch.TIMER_OWNER,
                type = ForegroundServiceType.SPECIAL_USE,
                content = content,
            ),
        )
    }

    /**
     * What the saved timer alarm needs after a restore ([ScheduleSwitch.planRestore] decides; the saved alarm state is the source of truth):
     *
     *  • Still in the future: back into AlarmManager with the same trigger time; the countdown notification is posted again
     *    when something was actually lost (a boot or update, or the alarm was gone from AlarmManager).
     *  • Due, but not more than 2 minutes ago: rings as a normal expiry (the same path the alarm broadcast takes).
     *  • More than 2 minutes late: a silent "Missed timer" notice, and nothing else. The state stays, so opening the app
     *    finishes the run exactly as it does for a timer that ran out while the app was closed, and rings once.
     *
     * With the app on screen a late timer is left to the screen, which finishes it itself.
     */
    private suspend fun onRestore(req: RestoreRequest) {
        val plan = ScheduleSwitch.planRestore(context, req)
        val appOnScreen = ScreenSwitch.appOnScreen
        val line = when (plan.action) {
            RestoreAction.NONE -> "no timer to restore"
            RestoreAction.REARM -> {
                val state = plan.timer!!
                val lost = !ScheduleSwitch.isArmedInSystem(context)
                ScheduleSwitch.rearm(context, state)
                if (lost || req.reason != RestoreReason.PROCESS_START) {
                    val remainingSecs = ((state.triggerEpoch - req.nowEpochMs) / 1000L).coerceAtLeast(1L)
                    claimTimerNotification(ScreenSwitch.timer(state.taskName, remainingSecs, req.nowEpochMs))
                }
                "timer re-armed, due ${ScreenSwitch.formatDue(state.triggerEpoch)}"
            }
            RestoreAction.RING_LATE -> {
                val state = plan.timer!!
                if (appOnScreen) {
                    "timer due ${ScreenSwitch.formatDue(state.triggerEpoch)}: app open, left to the screen"
                } else {
                    // The same steps as the alarm broadcast: Scheduled → Ringing (once), then ask for the ring.
                    if (ScheduleSwitch.onAlarmFired(context)) {
                        val ringing = ScheduleSwitch.ringingTimer(context)
                        if (ringing != null) {
                            withTimeoutOrNull(RING_BUDGET_MS) {
                                RingSwitch.requestRing(context, bus, net, clock, ringing.taskName, ringing.taskType)
                            }
                        }
                    }
                    "timer was due ${ScreenSwitch.formatDue(state.triggerEpoch)}: rung as a late alarm"
                }
            }
            RestoreAction.MISSED -> {
                val state = plan.timer!!
                if (!appOnScreen) {
                    notes().edit().putBoolean(KEY_MISSED, true).apply()
                    tell(NOTIFICATION_POST, ScreenSwitch.missed(state.taskName, state.triggerEpoch).toFields())
                }
                "timer missed (was due ${ScreenSwitch.formatDue(state.triggerEpoch)}): silent notice, waits for the app"
            }
        }
        bus.publish(Topics.SYSTEM_RESTORE_REPORTED, "alarm-ringer (${req.reason}): $line", CAPABILITY_ID)
    }

    /** Takes the "Missed timer" notice away, if one was posted (7.94.1): it may stand since before the process started, so that is kept in a file. */
    private suspend fun hideMissed() {
        if (!notes().getBoolean(KEY_MISSED, true)) return
        if (tell(SCREEN_CANCEL_MISSED)) notes().edit().putBoolean(KEY_MISSED, false).apply()
    }

    private fun notes() = context.getSharedPreferences(NOTES, Context.MODE_PRIVATE)

    /**
     * Sends [fields] to [to], a folder of this capability or another one, and waits for the answer. A reply that is not Ok is logged here (the bus log
     * shows the packet and where it stopped); true means it was handled.
     */
    private suspend fun tell(to: Address, fields: Fields = Fields.EMPTY): Boolean {
        val reply = port.call<Fields, Unit>(to, fields)
        if (reply !is Reply.Ok<*>) Log.w(TAG, "$to did not get through: $reply")
        return reply is Reply.Ok<*>
    }

    private companion object {
        const val CAPABILITY_ID = "alarm-ringer"
        const val TAG = "SchedulerAlarm"
        const val NOTES = "eevdf_alarm_state_v2"   // the same file as the alarm state, under a key of its own
        const val KEY_MISSED = "missed_posted"

        // The alarm commands, served on the packet network (7.36.0). Senders: task-list-screen (the timer owner) and multi-device-sync.
        val SCHEDULE_START = Address("alarm-ringer", "schedule.start")
        val SCHEDULE_PAUSE = Address("alarm-ringer", "schedule.pause")
        val SCHEDULE_CANCEL = Address("alarm-ringer", "schedule.cancel")
        val SCHEDULE_DELAY_START = Address("alarm-ringer", "delay.start")
        val RING_EXPIRE = Address("alarm-ringer", "ring.start")
        val RING_STOP = Address("alarm-ringer", "ring.stop")
        val NOTIFICATION_POST = Address("notification", "post")
        /** Hears that Android refused a claim on the foreground service (7.80.4). */
        val SERVICE_CLAIM = Address("alarm-ringer", "service-claim.changed")
        val EXCLUDED_APP_IN_FRONT = Address("alarm-ringer", "excluded-app.check")

        // What the folders answer (7.46.0): each is served by that folder's own endpoint file and declared in the manifest's `serves`.
        val SCHEDULE_ARM = Address("alarm-ringer", "schedule", "saved-timer.plan")
        val SCHEDULE_CANCEL_FOR = Address("alarm-ringer", "schedule", "saved-timer.cancel")
        val RING_NOW = Address("alarm-ringer", "ring", "sound.start")
        val RING_PAUSE = Address("alarm-ringer", "ring", "countdown.pause")
        val RING_STOP_NOW = Address("alarm-ringer", "ring", "sound.stop")
        val RING_CANCEL_SCHEDULED = Address("alarm-ringer", "ring", "sound.cancel")
        val RING_ABANDON = Address("alarm-ringer", "ring", "guard.delete")
        val SCREEN_SHOW_TIMER = Address("alarm-ringer", "screen", "timer.show")
        val SCREEN_SHOW_DELAY = Address("alarm-ringer", "screen", "delay.show")
        val SCREEN_HIDE_TIMER = Address("alarm-ringer", "screen", "timer.hide")
        val SCREEN_HIDE_EXPIRED = Address("alarm-ringer", "screen", "expired.hide")
        val SCREEN_CANCEL_MISSED = Address("alarm-ringer", "screen", "missed.hide")
        /** The late ring of a restore, kept inside the bus's 5 s limit. */
        const val RING_BUDGET_MS = 4_000L
    }
}
