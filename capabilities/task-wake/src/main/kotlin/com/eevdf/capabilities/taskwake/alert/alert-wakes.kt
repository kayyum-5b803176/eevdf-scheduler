package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.eventbus.ForegroundClaimResult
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
import com.eevdf.kernel.network.Reply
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
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.toFields

/** The code of the `alert/` folder (7.43.0): the wake card, the alert (ring, notification, wake lock) and the screens. Reached only through [AlertSwitch]. */
internal class AlertWakes(private val s: WakeState) : AlertSwitch {
    // The shared state lives in WakeState; these read and write it, so the code below is unchanged from the single class.
    private var foreground by s::foreground

    // What only this folder knows (7.52.0): which wake is ringing, whether an alert started with the app closed still holds the process,
    // and the card that is up. Nobody else writes them; the alert screen reads the card through [current].
    private var alerting: String? = null
    @Volatile private var bgAlert = false
    /** The id of a notice posted here because the claim did not show one; who posts, cancels (7.94.1). */
    @Volatile private var postedId: Int? = null
    @Volatile private var shownSpec: CardSpec? = null

    /** The one card slot (7.53.0): who holds the wake card now. Written only under the [WakeState] lock, read by anyone. */
    private val cardSlot = CardSlot<WakeSlot>()

    override fun slot(): WakeSlot? = cardSlot.held

    override fun current(): CardSpec? = shownSpec
    private val lock get() = s.lock
    private val appContext get() = s.appContext
    private val bus get() = s.bus

    /** This folder's way onto the network: it names only the destination of each send (ring decisions, 7.37.0; claims, 7.38.0). */
    private val port = s.net.port(Node("task-wake", "alert", "alert-wakes.kt"))

    internal suspend fun showCardLocked(kind: WakeCard, id: String, card: CardSpec): Boolean {
        if (!cardSlot.take(WakeSlot(kind, id))) {
            val now = cardSlot.held
            Log.w("TaskWakeAlert", "card $kind $id not shown: ${now?.kind} ${now?.id} holds the place")
            return false
        }
        shownSpec = card
        bus.publish(Topics.CARD_SHOW, card, WakeIds.CAPABILITY_ID)
        return true
    }

    /**
     * Alerts once per [key]. The wake's profile always rings (`wake.alert-requested`, answered by sound and
     * vibration). With the app closed it also does what an expired timer does: holds the screen-on wake lock,
     * claims `foreground-service` so the process stays alive, and posts the alert notification — which takes
     * over the lock screen when the "lock screen overlay" setting is on, exactly as the timer's does.
     * With multi-device sync in Handover mode a phone that is not the one in use stays silent. So does this Android user
     * when the "Foreground user" setting is on and another user of the phone is in front.
     */
    internal suspend fun alertLocked(
        key: String, taskId: String, taskName: String, title: String, text: String, profile: String, pause: Boolean,
    ) {
        if (alerting == key) return
        alerting = key
        // "Foreground user" setting: on, and this Android user is not the one in front → the same silent path as Handover.
        // Off → never asked. When quiet, the Handover question is skipped: the answer is already silent.
        val silent = (ForegroundUserPrefs.isEnabled(appContext) && !isUserInFront()) || shouldStaySilent()
        if (!foreground) {
            bgAlert = true
            WakeAlertWakeLock.acquire(appContext)
            // How the notification is posted: as an expired timer's — banner off for another phone or an excluded app in front,
            // full-screen page on with the Lock Screen Overlay setting (see WakeAlertPolicy).
            val style = WakeAlertPolicy.decide(silent, isExcludedAppInFront(), NotificationPrefs.isLockScreenOverlayEnabled(appContext))
            val content = WakeNotificationContent.alert(taskId, title, text, style.suppressBanner, style.attachFullScreenIntent, pause)
            val claim = port.call<Fields, ForegroundClaimResult>(
                WakeIds.CLAIM_START,
                ForegroundServiceRequest(ownerId = WakeIds.ALERT_OWNER, type = ForegroundServiceType.SPECIAL_USE, content = content).toFields(),
            )
            // A ring never sounds without its notice (7.55.1): the claim's notification IS the notice, so when the claim did not
            // hold (refused by Android, or no answer) the same content is posted as an ordinary notification instead.
            val held = (claim as? Reply.Ok<ForegroundClaimResult>)?.value == ForegroundClaimResult.HELD
            if (held) {
                Log.i("TaskWakeAlert", "ring $taskId: app closed, claim held")
                verifyShown(content)
            } else {
                Log.w("TaskWakeAlert", "ring $taskId: app closed, claim did not hold ($claim); the notice is posted instead")
                postAlert(content)
            }
        } else {
            Log.i("TaskWakeAlert", "ring $taskId: app shown, no notice needed")
        }
        if (!silent) bus.publish(Topics.WAKE_ALERT_REQUESTED, profile, WakeIds.CAPABILITY_ID)
    }

    /**
     * A held claim is not proof that the notice is on screen (7.55.1): a moment later `notification` is asked whether it is.
     * If not, the line says why (notifications off, channel blocked) and the same content is posted as an
     * ordinary notification, so a ring is never left without its notice. Off the alert's lock: it waits.
     */
    private fun verifyShown(content: NotificationContent) {
        s.scope.launch {
            delay(VERIFY_DELAY_MS)
            try {
                val answer = port.call<Fields, Fields>(WakeIds.NOTIFICATION_READ, Fields.of("id" to content.id, "channel" to content.channelId))
                val state = answer.orNull()
                if (state == null) {
                    Log.w("TaskWakeAlert", "could not check the notice: $answer")
                    return@launch
                }
                if (state.boolean("showing")) {
                    Log.i("TaskWakeAlert", "notice ${content.id} is showing")
                    return@launch
                }
                Log.w(
                    "TaskWakeAlert",
                    "notice ${content.id} is NOT showing: app notifications enabled=${state.boolean("enabled")}, " +
                        "channel importance=${state.long("importance")}, claim held but no notification; posting it instead",
                )
                if (bgAlert) postAlert(content)   // answered in the meantime: nothing to show any more
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("TaskWakeAlert", "could not check the notice: $e")
            }
        }
    }

    private suspend fun postAlert(content: NotificationContent) {
        postedId = content.id
        port.postNotice(content)
    }

    private companion object { const val VERIFY_DELAY_MS = 1_500L }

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
    private suspend fun shouldStaySilent(): Boolean = try {
        port.call<Unit, Boolean>(WakeIds.SHOULD_RING, Unit, WakeIds.SHOULD_RING_TIMEOUT_MS).orNull() == false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    internal suspend fun hideCardLocked(kind: WakeCard, id: String) {
        if (!cardSlot.free(WakeSlot(kind, id))) return
        shownSpec = null
        bus.publish(Topics.CARD_HIDE, WakeIds.WAKE_CARD_ID, WakeIds.CAPABILITY_ID)
    }

    internal suspend fun stopAlertLocked() {
        if (alerting != null) {
            alerting = null
            bus.publish(Topics.WAKE_ALERT_STOP_REQUESTED, Unit, WakeIds.CAPABILITY_ID)
        }
        if (bgAlert) {
            bgAlert = false
            port.call<String, Unit>(WakeIds.CLAIM_STOP, WakeIds.ALERT_OWNER)
            postedId?.let { id -> postedId = null; port.tellAlert(WakeIds.NOTIFICATION_CANCEL, "id" to id) }
            WakeAlertWakeLock.release()
            appContext.sendBroadcast(Intent(WakeAlertActivity.ACTION_ALERT_ENDED).setPackage(appContext.packageName))
        }
    }
}
