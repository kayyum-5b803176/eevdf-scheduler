package com.eevdf.capabilities.alarmringer

import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.alarmStoppedFields
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * Receives the Stop action from the expired-timer notification.
 *
 * The local broadcast to [ACTION_STOP_ALARM] stays as-is: both senders and
 * receivers of it ([AlarmActivity]) live inside this same capability, so it
 * is not a cross-capability boundary — rule 3 only governs communication
 * BETWEEN capabilities.
 *
 * What DID change: the old `com.eevdf.contract.control.AlarmActions` object
 * that held this constant lived in `:contract` specifically so
 * `task-list-screen`'s `MainActivity` could register for it across a
 * capability boundary. Now `Multicasts.ALARM_CHANGED` carries that cross-boundary
 * signal instead, and `AlarmActions` is retired entirely — `ACTION_STOP_ALARM`
 * becomes a private, capability-local constant again.
 *
 * The notification itself is a claim on `foreground-service`: letting go of the claim takes it down, whoever shows it (7.94.1; before, this
 * also cancelled the id, which did nothing).
 */
@AndroidEntryPoint
class AlarmStopReceiver : BroadcastReceiver() {

    @Inject lateinit var net: CoreRouter

    override fun onReceive(context: Context, intent: Intent) {
        // Capture the ringing task's name BEFORE stopping — stopping clears
        // the persisted AlarmState, and Multicasts.ALARM_CHANGED's payload is the
        // stopped task's name per the known-topics table. Falls back to an
        // empty string rather than skipping the publish: sound/vibration's
        // subscribers only need to know an alarm stopped, not which one.
        val ringingTaskName = ScheduleSwitch.ringingTimer(context)?.taskName.orEmpty()

        // Stop the foreground service (releases WakeLock too)
        AlarmForegroundService.stopAlarm(context)
        // Local broadcast so AlarmActivity (same capability) can close itself
        context.sendBroadcast(Intent(ACTION_STOP_ALARM))

        runBlocking {
            // Waited for, as in AlarmForegroundService: sound and vibration have stopped when this returns.
            net.port(Node("alarm-ringer", "ring", "alarm-stop-receiver.kt")).multicast(Multicasts.ALARM_CHANGED, alarmStoppedFields(ringingTaskName)).await()
            // The expired notification is a claim on foreground-service: let go of it too, in case the
            // worker service is not running to do it. Safe if it is not held.
            ClaimLine(net, "ring", "alarm-stop-receiver.kt").stop(ScreenSwitch.EXPIRE_OWNER)
        }
    }

    companion object {
        const val ACTION_STOP_ALARM    = "com.eevdf.scheduler.ACTION_STOP_ALARM"
        const val ACTION_TIMER_EXPIRED = "com.eevdf.scheduler.ACTION_TIMER_EXPIRED"
    }
}
