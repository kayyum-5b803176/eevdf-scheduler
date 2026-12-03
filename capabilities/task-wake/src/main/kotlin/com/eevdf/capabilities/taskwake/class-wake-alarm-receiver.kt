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
 * AlarmManager says a deadline / realtime transition came due (a realtime window opened, a deadline period
 * began, a sleeper's time ran out). The receiver only hands over to [WakeCoordinator], which announces what
 * became runnable on the bus, decides whether it may preempt, and plans the next alarm. Cold process: Hilt
 * builds the coordinator, which restores what was pending.
 */
@AndroidEntryPoint
class ClassWakeAlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var coordinator: WakeCoordinator

    override fun onReceive(context: Context, intent: Intent) {
        val target = intent.getLongExtra(ClassWakeScheduler.EXTRA_TARGET_MS, System.currentTimeMillis())
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                coordinator.onClassTransition(target)
            } finally {
                pending.finish()
            }
        }
    }
}
