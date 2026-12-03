package com.eevdf.capabilities.taskwake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The Dismiss button of the preempt alert's notification: answers the card that is up with Dismiss. */
@AndroidEntryPoint
class WakeActionReceiver : BroadcastReceiver() {

    @Inject lateinit var coordinator: WakeCoordinator

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DISMISS) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                coordinator.answerShown(accepted = false)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.eevdf.scheduler.ACTION_WAKE_ALERT_DISMISS"
    }
}
