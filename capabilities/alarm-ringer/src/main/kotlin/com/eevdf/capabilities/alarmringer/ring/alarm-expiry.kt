package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.util.Log
import com.eevdf.capabilities.permissions.PermissionChecker
import com.eevdf.capabilities.settingsstorage.contract.ForegroundUserPrefs
import com.eevdf.capabilities.settingsstorage.contract.NotificationPrefs
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.ServiceLaunch
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import kotlinx.coroutines.CancellationException

/**
 * Everything that happens the moment a timer expires, up to the notification being on screen.
 * Used by both entry points — [TimerAlarmReceiver] (AlarmManager, possibly a dead process) and
 * the bus handler (`alarm.timer-expire-requested`, app alive):
 *
 *  1. Only the first expiry rings (the guard that used to live in the service).
 *  2. Keep the screen/CPU awake at once (short lock; the service takes over with the long one).
 *  3. Decide how to ring — the decision that used to be made inside the service, unchanged:
 *     is the app on screen, is an excluded app in front, does another phone ring instead
 *     (asked over the network, 1 s), is the lock-screen overlay enabled — and, with the "Foreground user"
 *     setting on, is this Android user the one in front (asked over the network, 1 s; if not, ring silently).
 *  4. Hand the decision to the service in memory ([AlarmRingHandoff]).
 *  5. Ask `foreground-service`, over the bus, to show the "Timer expired" notification and keep the
 *     process alive — with [AlarmForegroundService] to start once it is showing. This is the event
 *     you see in the bus log as `foreground-service.start-requested` / `.started`.
 *
 * The service then rings (publishes `alarm.ringing`, broadcast, full-screen fallback). Nothing here
 * or there builds or posts a notification.
 */
internal object AlarmExpiry {

    private const val TAG = "SchedulerAlarm"
    private const val CAPABILITY_ID = "alarm-ringer"

    /** This file's way to the ring-decision answers: from this file, to the destination only (7.37.0). */
    private val NODE = Node("alarm-ringer", "ring", "alarm-expiry.kt")
    private val USER_IN_FRONT = Address("app-foreground", "user.check")
    private val ON_SCREEN = Address("app-foreground", "screen.check")
    private val SHOULD_RING = Address("multi-device-sync", "alarm", "ring.check")

    /** How long to wait for the multi-device ring decision before ringing anyway. */
    private const val SHOULD_RING_TIMEOUT_MS = 1_000L

    /** How long to wait for "is this user in front?" before ringing anyway. */
    private const val USER_FOREGROUND_TIMEOUT_MS = 1_000L

    /** How long to wait for "is the app on the screen?" before showing the alarm as if it were not. */
    private const val ON_SCREEN_TIMEOUT_MS = 1_000L

    /** The CPU stays awake this long while the claim and the service come up. */
    private const val PRE_SERVICE_WAKE_MS = 15_000L

    suspend fun requestRing(context: Context, bus: EventBus, net: CoreRouter, clock: Clock, taskName: String, taskType: String) {
        if (!AlarmRingHandoff.tryBegin()) {
            Log.d(TAG, "EXPIRE ignored: an alarm is already ringing (duplicate delivery?)")
            return
        }
        AlarmWakeLock.acquire(context, PRE_SERVICE_WAKE_MS)
        try {
            // Asked over the bus (rule 3), never a direct import. AND-ed with our own overlay signal so the alarm screen itself cannot count as
            // "the user is using the app" (see AlarmOverlayTracker's KDoc).
            val appForeground = !ScreenSwitch.overlayShowing && isAppOnScreen(net)

            // Best-effort UsageStatsManager read for the Exclude App feature only; any failure
            // degrades to "no match" and must never take down the alarm itself.
            val foregroundPkg = if (appForeground) null else try {
                DecideSwitch.foregroundPackage(context)
            } catch (e: Exception) {
                Log.w(TAG, "getForegroundPackage failed, treating as no match", e)
                null
            }
            val excludeAppMatch = !appForeground && NotificationPrefs.isAppExcluded(context, foregroundPkg)

            // Multi-device sync (asked over the bus, never imported): in Handover mode only the
            // phone used last rings. No answer within a second means ring as always.
            // "Foreground user" setting: on, and this Android user is not the one in front → the same silent path
            // (card and notification, no sound, vibration, banner or full-screen page). Off → never asked. When it is
            // on and says quiet, the Handover question is skipped: the answer is already silent.
            val quiet = ForegroundUserPrefs.isEnabled(context) && !isUserInFront(net)
            val silent = quiet || shouldStaySilent(net, taskName)

            val policy = DecideSwitch.decide(
                appForeground = appForeground,
                excludeAppMatch = excludeAppMatch,
                lockScreenOverlayEnabled = NotificationPrefs.isLockScreenOverlayEnabled(context),
            )
            val decision = if (silent) policy.copy(suppressBanner = true, attachFullScreenIntent = false) else policy
            AlarmDeliveryLog.recordRinging(context, taskName, clock.nowEpochMillis())

            Log.d(
                TAG,
                "EXPIRE decision: appForeground=$appForeground foregroundPkg=$foregroundPkg quietUser=$quiet " +
                    "excludeAppMatch=$excludeAppMatch suppressBanner=${decision.suppressBanner} " +
                    "attachFullScreenIntent=${decision.attachFullScreenIntent} " +
                    "canUseFullScreenIntent=${PermissionChecker.canUseFullScreenIntent(context)}"
            )

            AlarmRingHandoff.put(
                AlarmRingHandoff.Pending(taskName, taskType, silent, decision.attachFullScreenIntent)
            )
            ClaimLine(net, "ring", "alarm-expiry.kt").start(
                ForegroundServiceRequest(
                    ownerId = ScreenSwitch.EXPIRE_OWNER,
                    type = ForegroundServiceType.SPECIAL_USE,
                    content = ScreenSwitch.expired(
                        taskName, clock.nowEpochMillis(), decision.suppressBanner, decision.attachFullScreenIntent,
                    ),
                    launch = ServiceLaunch(AlarmForegroundService::class.java.name, AlarmForegroundService.ACTION_TIMER_EXPIRE),
                ),
            )
        } catch (e: CancellationException) {
            AlarmRingHandoff.clear()
            throw e
        } catch (e: Exception) {
            // Never leave the guard set: a later expiry must still be able to ring.
            Log.e(TAG, "EXPIRE failed before the alarm could be shown", e)
            AlarmRingHandoff.clear()
            AlarmWakeLock.release()
        }
    }

    /**
     * Is the app on the screen? Asked of `app-foreground` (7.80.4). No answer within a second means no: the alarm then comes with its
     * banner and full-screen page, which is one too many rather than one too few.
     */
    private suspend fun isAppOnScreen(net: CoreRouter): Boolean = try {
        net.port(NODE).call<Unit, Boolean>(ON_SCREEN, Unit, ON_SCREEN_TIMEOUT_MS).orNull() == true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /**
     * Is this Android user the one in front? Asked of `app-foreground` over the packet network (never imported). No answer within a
     * second (a lost, refused or failed packet included) means yes: the alarm rings as always — an extra ring is better than a missed one.
     */
    private suspend fun isUserInFront(net: CoreRouter): Boolean = try {
        net.port(NODE).call<Unit, Boolean>(USER_IN_FRONT, Unit, USER_FOREGROUND_TIMEOUT_MS).orNull() != false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        true
    }

    /** Should another phone ring instead? Asked of `multi-device-sync`. Only a clear "no" is silent; no answer within a second means ring. */
    private suspend fun shouldStaySilent(net: CoreRouter, taskName: String): Boolean = try {
        net.port(NODE).call<String, Boolean>(SHOULD_RING, taskName, SHOULD_RING_TIMEOUT_MS).orNull() == false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
}
