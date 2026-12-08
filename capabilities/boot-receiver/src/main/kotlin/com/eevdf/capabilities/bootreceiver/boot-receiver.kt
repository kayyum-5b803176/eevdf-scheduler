package com.eevdf.capabilities.bootreceiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The phone booted and was unlocked, or the app was updated: AlarmManager has forgotten every alarm. This only turns the
 * broadcast into a restore request ([BootRestorer]); the features rebuild their own alarms. The broadcast is held open
 * (goAsync) until every participant has finished or the time limit passes, so the process is not stopped half-way.
 *
 * Not directBootAware: Android delivers these only after the first unlock, so nothing here runs against locked storage.
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var restorer: BootRestorer

    override fun onReceive(context: Context, intent: Intent) {
        val reason = BootRestorer.reasonFor(intent.action) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                restorer.restore(reason)
            } finally {
                pending.finish()
            }
        }
    }
}
