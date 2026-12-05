package com.eevdf.capabilities.alarmringer

import android.content.Context
import android.util.Log
import com.eevdf.capabilities.permissions.PermissionChecker
import com.eevdf.capabilities.settingsstorage.state.NotificationPrefs
import com.eevdf.capabilities.settingsstorage.state.QuietPrefs
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.ServiceLaunch
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.eventbus.UserLinkRing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Everything that happens the moment a timer expires, up to the notification being on screen.
 * Used by both entry points — [TimerAlarmReceiver] (AlarmManager, possibly a dead process) and
 * the bus handler (`alarm.timer-expire-requested`, app alive):
 *
 *  1. Only the first expiry rings (the guard that used to live in the service).
 *  2. Keep the screen/CPU awake at once (short lock; the service takes over with the long one).
 *  3. Decide how to ring — the decision that used to be made inside the service, unchanged:
 *     is the app on screen, is an excluded app in front, does another phone ring instead
 *     (asked over the bus, 1 s), does another Android user of this phone ring instead (asked over the bus, a few seconds
 *     at most), is the lock-screen overlay enabled.
 *  4. Hand the decision to the service in memory ([AlarmRingHandoff]).
 *  5. Ask `foreground-service`, over the bus, to show the "Timer expired" notification and keep the
 *     process alive — with [AlarmForegroundService] to start once it is showing. This is the event
 *     you see in the event log as `foreground-service.start-requested` / `.started`.
 *
 * The service then rings (publishes `alarm.ringing`, broadcast, full-screen fallback). Nothing here
 * or there builds or posts a notification.
 */
internal object AlarmExpiry {

    private const val TAG = "SchedulerAlarm"
    private const val CAPABILITY_ID = "alarm-ringer"

    /** How long to wait for the multi-device ring decision before ringing anyway. */
    private const val SHOULD_RING_TIMEOUT_MS = 1_000L

    /** Another Android user of this phone rings instead. No answer within the shared limit means this one rings. */
    private suspend fun otherUserRings(bus: EventBus, taskName: String): Boolean = try {
        withTimeoutOrNull(UserLinkRing.ASK_TIMEOUT_MS) {
            bus.request(Topics.USER_LINK_MAY_RING_REQUESTED, taskName, CAPABILITY_ID)
        } == false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** The CPU stays awake this long while the claim and the service come up. */
    private const val PRE_SERVICE_WAKE_MS = 20_000L

    suspend fun requestRing(context: Context, bus: EventBus, clock: Clock, taskName: String, taskType: String) {
        if (!AlarmRingHandoff.tryBegin()) {
            Log.d(TAG, "EXPIRE ignored: an alarm is already ringing (duplicate delivery?)")
            return
        }
        // "Foreground user" on, and this Android user is not the one in front: nothing a person would notice (sound, vibration,
        // banner, full-screen page, screen wake). The alarm itself runs on exactly as before.
        val quiet = QuietPrefs.shouldStayQuiet(context)
        AlarmWakeLock.acquire(context, PRE_SERVICE_WAKE_MS, screen = !quiet)
        try {
            // app.foreground-changed (rule 3): reached via the bus's retained value, never a direct
            // import. AND-ed with our own overlay signal so the alarm screen itself cannot count as
            // "the user is using the app" (see AlarmOverlayTracker's KDoc).
            val appForeground = (bus.getLast(Topics.APP_FOREGROUND_CHANGED) ?: false) &&
                !AlarmOverlayTracker.isShowing

            // Best-effort UsageStatsManager read for the Exclude App feature only; any failure
            // degrades to "no match" and must never take down the alarm itself.
            val foregroundPkg = if (appForeground) null else try {
                ForegroundAppDetector.getForegroundPackage(context)
            } catch (e: Exception) {
                Log.w(TAG, "getForegroundPackage failed, treating as no match", e)
                null
            }
            val excludeAppMatch = !appForeground && NotificationPrefs.isAppExcluded(context, foregroundPkg)

            // Multi-device sync (asked over the bus, never imported): in Handover mode only the
            // phone used last rings. No answer within a second means ring as always.
            val silentHere = try {
                withTimeoutOrNull(SHOULD_RING_TIMEOUT_MS) {
                    bus.request(Topics.ALARM_SHOULD_RING_REQUESTED, taskName, CAPABILITY_ID)
                } == false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            // Cross-user cards (asked over the bus too): when this phone rings, only ONE Android user of it does. A user
            // that is not the one in front may wait a few seconds for the one in front to say it rings.
            val silent = quiet || silentHere || otherUserRings(bus, taskName)

            val policy = AlarmNotificationPolicy.decide(
                appForeground = appForeground,
                excludeAppMatch = excludeAppMatch,
                lockScreenOverlayEnabled = NotificationPrefs.isLockScreenOverlayEnabled(context),
            )
            val decision = if (silent) policy.copy(suppressBanner = true, attachFullScreenIntent = false) else policy
            AlarmDeliveryLog.recordRinging(context, taskName, clock.nowEpochMillis())

            Log.d(
                TAG,
                "EXPIRE decision: appForeground=$appForeground foregroundPkg=$foregroundPkg " +
                    "excludeAppMatch=$excludeAppMatch suppressBanner=${decision.suppressBanner} " +
                    "attachFullScreenIntent=${decision.attachFullScreenIntent} " +
                    "canUseFullScreenIntent=${PermissionChecker.canUseFullScreenIntent(context)}"
            )

            AlarmRingHandoff.put(
                AlarmRingHandoff.Pending(taskName, taskType, silent, decision.attachFullScreenIntent, quiet)
            )
            bus.publish(
                Topics.FOREGROUND_SERVICE_START_REQUESTED,
                ForegroundServiceRequest(
                    ownerId = AlarmNotificationContent.EXPIRE_OWNER,
                    type = ForegroundServiceType.SPECIAL_USE,
                    content = AlarmNotificationContent.expired(
                        taskName, clock.nowEpochMillis(), decision.suppressBanner, decision.attachFullScreenIntent,
                    ),
                    launch = ServiceLaunch(AlarmForegroundService::class.java.name, AlarmForegroundService.ACTION_TIMER_EXPIRE),
                ),
                CAPABILITY_ID,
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
}
