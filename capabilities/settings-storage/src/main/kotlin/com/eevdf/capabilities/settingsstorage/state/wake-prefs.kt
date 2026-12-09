package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences

/**
 * Preferences of the scheduled-wake feature (`task-wake`), set on Settings →
 * platform → alarm.
 *
 *   • Restore alarms after reboot (key `rearm_on_boot`) — ON (default): `boot-receiver` publishes
 *     `system.restore-requested` after a boot (once unlocked), an app update and a process start, and
 *     `task-wake` / `alarm-ringer` set their alarms again (a timer or wake more than 2 minutes late
 *     gets a silent "missed" notice). OFF: nothing is published, restored or announced; alarms are
 *     set again the next time the app is opened. The main switch of the whole capability.
 */
object WakePrefs {

    private const val PREFS_NAME = "wake_prefs"
    private const val KEY_REARM_ON_BOOT = "rearm_on_boot"
    private const val KEY_CLASS_WAKE_DEADLINE = "class_wake_deadline"
    private const val KEY_CLASS_WAKE_REALTIME = "class_wake_realtime"
    private const val KEY_LINUX_RULE_SCHEDULED = "linux_rule_scheduled_wake"
    private const val KEY_CLASS_END_DEADLINE = "class_end_deadline"
    private const val KEY_CLASS_END_REALTIME = "class_end_realtime"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isRearmOnBootEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_REARM_ON_BOOT, true)

    fun setRearmOnBootEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_REARM_ON_BOOT, enabled).apply()
    }

    /**
     * Whether a task of [schedulerClass] ("dl_sched_class" / "rt_sched_class") may ask to preempt when it
     * becomes runnable by itself (class wake). On by default; any other class never does.
     */
    fun isClassWakeEnabled(ctx: Context, schedulerClass: String): Boolean = when (schedulerClass) {
        "dl_sched_class" -> prefs(ctx).getBoolean(KEY_CLASS_WAKE_DEADLINE, true)
        "rt_sched_class" -> prefs(ctx).getBoolean(KEY_CLASS_WAKE_REALTIME, true)
        else             -> false
    }

    /**
     * Whether the END alert of [schedulerClass] is on: when the deadline budget of a task is spent ("dl_sched_class") or
     * its realtime window closes ("rt_sched_class") while that task — or a task inside it — is running, a card asks to
     * Dismiss or Pause. On by default; any other class never alerts.
     */
    fun isClassEndAlertEnabled(ctx: Context, schedulerClass: String): Boolean = when (schedulerClass) {
        "dl_sched_class" -> prefs(ctx).getBoolean(KEY_CLASS_END_DEADLINE, true)
        "rt_sched_class" -> prefs(ctx).getBoolean(KEY_CLASS_END_REALTIME, true)
        else             -> false
    }

    fun setClassEndAlertEnabled(ctx: Context, schedulerClass: String, enabled: Boolean) {
        val key = when (schedulerClass) {
            "dl_sched_class" -> KEY_CLASS_END_DEADLINE
            "rt_sched_class" -> KEY_CLASS_END_REALTIME
            else             -> return
        }
        prefs(ctx).edit().putBoolean(key, enabled).apply()
    }

    /**
     * Whether a scheduled (alarm / timer) wake decides preemption by Linux's rules inside a class: a realtime wake
     * needs a STRICTLY higher priority and a deadline wake an EARLIER deadline. Off (the default) keeps the
     * original rule, where an equal priority may preempt. Class order (stop > deadline > realtime > fair > idle) is
     * the same either way.
     */
    fun isLinuxWakeRuleEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_LINUX_RULE_SCHEDULED, false)

    fun setLinuxWakeRuleEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_LINUX_RULE_SCHEDULED, enabled).apply()
    }

    /**
     * Calls [listener] after any wake setting changes. SharedPreferences holds listeners weakly, so the caller
     * must keep a reference to [listener] for as long as it wants to hear.
     */
    fun registerChangeListener(ctx: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(ctx).registerOnSharedPreferenceChangeListener(listener)
    }

    fun setClassWakeEnabled(ctx: Context, schedulerClass: String, enabled: Boolean) {
        val key = when (schedulerClass) {
            "dl_sched_class" -> KEY_CLASS_WAKE_DEADLINE
            "rt_sched_class" -> KEY_CLASS_WAKE_REALTIME
            else             -> return
        }
        prefs(ctx).edit().putBoolean(key, enabled).apply()
    }
}
