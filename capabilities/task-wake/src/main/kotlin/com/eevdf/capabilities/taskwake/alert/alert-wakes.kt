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

/** The code of the `alert/` folder (7.43.0): the wake card, the alert (ring, notification, wake lock) and the screens. Reached only through [AlertSwitch]. */
internal class AlertWakes(private val s: WakeState) : AlertSwitch {
    // The shared state lives in WakeState; these read and write it, so the code below is unchanged from the single class.
    private var foreground by s::foreground
    private var shownCard by s::shownCard
    private var alerting by s::alerting
    private var shownSpec by s::shownSpec
    private var bgAlert by s::bgAlert
    private val lock get() = s.lock
    private val appContext get() = s.appContext
    private val bus get() = s.bus

    /** This folder's way onto the network: it names only the destination of each send (ring decisions, 7.37.0; claims, 7.38.0). */
    private val port = s.net.port(Node("task-wake", "alert", "alert-wakes.kt"))

    override suspend fun showCardLocked(card: CardSpec) {
        shownSpec = card
        bus.publish(Topics.CARD_SHOW, card, WakeIds.CAPABILITY_ID)
    }

    /**
     * Alerts once per [key]. The wake's profile always rings (`wake.alert-requested`, answered by sound and
     * vibration). With the app closed it also does what an expired timer does: holds the screen-on wake lock,
     * claims `foreground-service` so the process stays alive, and posts the alert notification — which takes
     * over the lock screen when the "lock screen overlay" setting is on, exactly as the timer's does.
     * With multi-device sync in Handover mode a phone that is not the one in use stays silent. So does this Android user
     * when the "Foreground user" setting is on and another user of the phone is in front.
     */
    override suspend fun alertLocked(
        key: String, taskId: String, taskName: String, title: String, text: String, profile: String, pause: Boolean,
    ) {
        if (alerting == key) return
        alerting = key
        // "Foreground user" setting: on, and this Android user is not the one in front → the same silent path as Handover.
        // Off → never asked. When quiet, the Handover question is skipped: the answer is already silent.
        val silent = (ForegroundUserPrefs.isEnabled(appContext) && !isUserInFront()) || shouldStaySilent(taskName)
        if (!foreground) {
            bgAlert = true
            WakeAlertWakeLock.acquire(appContext)
            // How the notification is posted: as an expired timer's — banner off for another phone or an excluded app in front,
            // full-screen page on with the Lock Screen Overlay setting (see WakeAlertPolicy).
            val style = WakeAlertPolicy.decide(silent, isExcludedAppInFront(), NotificationPrefs.isLockScreenOverlayEnabled(appContext))
            port.call<ForegroundServiceRequest, ForegroundClaimResult>(
                WakeIds.CLAIM_START,
                ForegroundServiceRequest(
                    ownerId = WakeIds.ALERT_OWNER,
                    type = ForegroundServiceType.SPECIAL_USE,
                    content = WakeNotificationContent.alert(taskId, title, text, style.suppressBanner, style.attachFullScreenIntent, pause),
                ),
            )
        }
        if (!silent) bus.publish(Topics.WAKE_ALERT_REQUESTED, profile, WakeIds.CAPABILITY_ID)
    }

    /** alarm-ringer is asked, never imported; no answer within a second (or any failure) means no: the banner shows. */
    private suspend fun isExcludedAppInFront(): Boolean = try {
        port.call<Unit, Boolean>(WakeIds.EXCLUDED_APP_IN_FRONT, Unit, WakeIds.EXCLUDED_APP_TIMEOUT_MS).orNull() == true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** app-foreground is asked, never imported; no answer within a second (or any failure) means yes: the alert rings. */
    private suspend fun isUserInFront(): Boolean = try {
        port.call<Unit, Boolean>(WakeIds.USER_IN_FRONT, Unit, WakeIds.USER_FOREGROUND_TIMEOUT_MS).orNull() != false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        true
    }

    /** Multi-device sync is asked, never imported; no answer within a second means ring as always. */
    private suspend fun shouldStaySilent(taskName: String): Boolean = try {
        port.call<String, Boolean>(WakeIds.SHOULD_RING, taskName, WakeIds.SHOULD_RING_TIMEOUT_MS).orNull() == false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    override suspend fun hideCardLocked() {
        shownCard = null
        shownSpec = null
        bus.publish(Topics.CARD_HIDE, WakeIds.WAKE_CARD_ID, WakeIds.CAPABILITY_ID)
    }

    override suspend fun stopAlertLocked() {
        if (alerting != null) {
            alerting = null
            bus.publish(Topics.WAKE_ALERT_STOP_REQUESTED, Unit, WakeIds.CAPABILITY_ID)
        }
        if (bgAlert) {
            bgAlert = false
            port.call<String, Unit>(WakeIds.CLAIM_STOP, WakeIds.ALERT_OWNER)
            WakeAlertWakeLock.release()
            appContext.sendBroadcast(Intent(WakeAlertActivity.ACTION_ALERT_ENDED).setPackage(appContext.packageName))
        }
    }

    private fun startHost(mode: String, taskId: String) {
        appContext.startActivity(
            Intent(appContext, WakeHostActivity::class.java).apply {
                putExtra(WakeHostActivity.EXTRA_MODE, mode)
                putExtra(WakeHostActivity.EXTRA_TASK_ID, taskId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    private suspend fun post(content: NotificationContent) {
        bus.publish(Topics.NOTIFICATION_POST_REQUESTED, content, WakeIds.CAPABILITY_ID)
    }

    override suspend fun cancelNotification(taskId: String) {
        bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, WakeNotificationContent.idOf(taskId), WakeIds.CAPABILITY_ID)
    }

    override suspend fun postMissed(taskId: String, taskName: String, targetEpochMs: Long) =
        post(WakeNotificationContent.missed(taskId, taskName, targetEpochMs))

    override suspend fun postNotice(taskId: String, title: String, text: String) =
        post(WakeNotificationContent.notice(taskId, title, text))

    override fun startPromptHost(taskId: String) = startHost(WakeHostActivity.MODE_PROMPT, taskId)

    override fun startStateHost(taskId: String) = startHost(WakeHostActivity.MODE_STATE, taskId)

}
