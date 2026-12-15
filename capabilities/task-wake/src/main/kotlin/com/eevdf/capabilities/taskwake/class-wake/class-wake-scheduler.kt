package com.eevdf.capabilities.taskwake

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.eevdf.capabilities.navigationroutes.AppRoutes

/**
 * The OS side of class wakes: ONE AlarmManager entry for the whole app, set for the soonest transition
 * ([ClassWakePlanner]). `setAlarmClock`, like [WakeScheduler] and the task timer, so it fires on time with
 * the screen off and the app closed. When it fires the coordinator handles what is due and plans the next.
 *
 * One entry rather than one per task: there is a single request code to find and cancel, and no way for a
 * deleted task to leave a stray alarm behind. It stores nothing — the tasks are the source of truth.
 */
internal object ClassWakeScheduler {

    const val ACTION_CLASS_TRANSITION = "com.eevdf.scheduler.ACTION_CLASS_WAKE_DUE"
    const val EXTRA_TARGET_MS = "class_wake_target_ms"

    private const val REQUEST_CODE = 0x434C5753          // "CLWS"

    private fun alarmManager(context: Context): AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun fireIntent(context: Context, targetMs: Long): Intent =
        Intent(context, ClassWakeAlarmReceiver::class.java).apply {
            action = ACTION_CLASS_TRANSITION
            putExtra(EXTRA_TARGET_MS, targetMs)
        }

    /** Arms (or moves) the alarm to [targetEpochMs]. Replaces any earlier one. */
    fun schedule(context: Context, targetEpochMs: Long) {
        ClassWakeStore(context).setArmedAt(targetEpochMs)
        val fire = PendingIntent.getBroadcast(
            context, REQUEST_CODE, fireIntent(context, targetEpochMs),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val show = PendingIntent.getActivity(
            context, REQUEST_CODE xor 0x5A5A5A5A,
            AppRoutes.main(context).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager(context).setAlarmClock(AlarmManager.AlarmClockInfo(targetEpochMs, show), fire)
    }

    /** Removes the alarm. Safe when none is set. */
    fun cancel(context: Context) {
        ClassWakeStore(context).setArmedAt(0L)
        val existing = PendingIntent.getBroadcast(
            context, REQUEST_CODE, Intent(context, ClassWakeAlarmReceiver::class.java).apply { action = ACTION_CLASS_TRANSITION },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager(context).cancel(existing)
        existing.cancel()
    }
}
