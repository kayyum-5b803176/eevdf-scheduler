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
 * The button of the alert's notification: Dismiss answers the card that is up with Dismiss; Pause (a class END
 * alert) answers it with Pause.
 */
@AndroidEntryPoint
class WakeActionReceiver : BroadcastReceiver() {

    @Inject lateinit var coordinator: WakeCoordinator

    override fun onReceive(context: Context, intent: Intent) {
        val accepted = when (intent.action) {
            ACTION_DISMISS -> false
            ACTION_PAUSE   -> true
            else           -> return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                coordinator.answerShown(accepted = accepted)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.eevdf.scheduler.ACTION_WAKE_ALERT_DISMISS"
        const val ACTION_PAUSE = "com.eevdf.scheduler.ACTION_WAKE_ALERT_PAUSE"
    }
}
