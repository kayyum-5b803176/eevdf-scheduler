package com.eevdf.capabilities.alarmringer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.network.CoreRouter
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Receives the AlarmManager entry scheduled at timer-start time — the doze-immune path, which
 * fires even when the process is dead.
 *
 * It no longer starts [AlarmForegroundService] itself. It checks the ghost-alarm guard and hands
 * over to [AlarmExpiry], which takes the wake lock first thing (inline, before any suspension, and
 * only for the first expiry so a duplicate cannot shorten the ringing alarm's lock), decides how to ring and asks the
 * `foreground-service` capability, over the bus, to show the "Timer expired" notification and
 * keep the process alive; the alarm service starts inside that. The broadcast is held open
 * (goAsync) until the request has been made.
 */
@AndroidEntryPoint
class TimerAlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var bus: EventBus
    @Inject lateinit var net: CoreRouter
    @Inject lateinit var clock: Clock

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    override fun onReceive(context: Context, intent: Intent) {
        if (!AlarmScheduler.onAlarmFired(context)) return

        val ringing = AlarmScheduler.currentState(context) as? AlarmState.Ringing ?: return

        val pending = goAsync()
        scope.launch {
            try {
                AlarmExpiry.requestRing(context.applicationContext, bus, net, clock, ringing.taskName, ringing.taskType)
            } finally {
                pending.finish()
            }
        }
    }
}
