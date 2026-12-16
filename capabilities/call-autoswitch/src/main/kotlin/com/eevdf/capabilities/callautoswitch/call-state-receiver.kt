package com.eevdf.capabilities.callautoswitch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.AutoSwitchPrefs
import com.eevdf.kernel.eventbus.CallState
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Listens for phone state changes and passes a genuine "call started" / "call ended" on.
 *
 * Registered in the manifest with PHONE_STATE so it fires even when the app process is dead (Android starts the process for
 * the broadcast). It decides only WHETHER a call began or ended; what to do about it is [CallSwitchHandler], which asks the
 * timer owner over the event bus. Nothing here — and nothing in this capability — writes tasks or the database.
 *
 * ── Flow ──────────────────────────────────────────────────────────────────────
 *   PHONE_STATE → this receiver ─ phone.call-state-changed (for the bus log and the "overlay shown" marker)
 *                               └ CallSwitchHandler.handle → timer.* / scheduler.* requests → timer owner
 *
 * The broadcast is held open with goAsync() until the handler has finished, so the process stays up for the few
 * milliseconds the requests take even when nothing else of the app is running. The wait is bounded, well inside the time
 * Android gives a receiver.
 *
 * ── State machine ─────────────────────────────────────────────────────────────
 *   IDLE  → RINGING / OFFHOOK : call started
 *   any   → IDLE              : call ended
 * The transition is tracked with [AutoSwitchPrefs.saveLastCallState], so it works even if this process was killed between
 * events. An OFFHOOK with no remembered state (app installed mid-call, prefs cleared) counts as a call start so the switch
 * is not silently skipped.
 */
@AndroidEntryPoint
class CallStateReceiver : BroadcastReceiver() {

    @Inject lateinit var bus: EventBus
    @Inject lateinit var callSwitchHandler: CallSwitchHandler

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    override fun onReceive(context: Context, intent: Intent) {
        // 7.70.1: every phone broadcast that reaches this receiver says so in Logcat (tag CallState), and so does every reason it stops,
        // because a call that never reaches the switch used to leave no trace at all.
        Log.i(TAG, "broadcast ${intent.action} state=${intent.getStringExtra(TelephonyManager.EXTRA_STATE)}")
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return

        // Feature guard — do nothing if call detection is disabled
        if (!AutoSwitchPrefs.isCallDetectionEnabled(context)) { Log.i(TAG, "ignored: call detection is off"); return }
        // Guard — do nothing if no interrupt slot has been assigned for call detection
        if (AutoSwitchPrefs.getCallSlot(context) == null) { Log.i(TAG, "ignored: no INT slot chosen for calls"); return }

        val newState  = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: run { Log.i(TAG, "ignored: no state in the broadcast"); return }
        val prevState = AutoSwitchPrefs.getLastCallState(context)

        val event: CallState? = when (newState) {
            TelephonyManager.EXTRA_STATE_RINGING,
            TelephonyManager.EXTRA_STATE_OFFHOOK ->
                if (prevState == TelephonyManager.EXTRA_STATE_IDLE || prevState == null) CallState.STARTED else null
            TelephonyManager.EXTRA_STATE_IDLE ->
                if (prevState == TelephonyManager.EXTRA_STATE_RINGING ||
                    prevState == TelephonyManager.EXTRA_STATE_OFFHOOK) CallState.ENDED else null
            else -> null
        }

        Log.i(TAG, "state $prevState -> $newState: " + (event?.let { "call ${it.name.lowercase()}" } ?: "no new start or end"))
        AutoSwitchPrefs.saveLastCallState(context, newState)
        if (event != null) announce(event)
    }

    private fun announce(state: CallState) {
        val pending = goAsync()
        scope.launch {
            try {
                bus.publish(Topics.PHONE_CALL_STATE_CHANGED, state, CAPABILITY_ID)
                val finished = withTimeoutOrNull(HANDLE_TIMEOUT_MS) { callSwitchHandler.handle(state) }
                if (finished == null) Log.w(TAG, "the switch for $state did not finish in ${HANDLE_TIMEOUT_MS} ms")
                else Log.i(TAG, "the switch for $state finished")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val CAPABILITY_ID = "call-autoswitch"
        const val TAG = "CallState"

        /** Under the ~10 s Android allows a receiver that called goAsync(). */
        const val HANDLE_TIMEOUT_MS = 8_000L
    }
}
