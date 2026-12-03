package com.eevdf.capabilities.taskwake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The clock or the time zone was changed. Realtime windows are wall-clock times, so the planned alarm would
 * now be wrong: plan it again from the new time.
 */
@AndroidEntryPoint
class WakeClockReceiver : BroadcastReceiver() {

    @Inject lateinit var coordinator: WakeCoordinator

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIME_CHANGED && intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                coordinator.replan()
            } finally {
                pending.finish()
            }
        }
    }
}
