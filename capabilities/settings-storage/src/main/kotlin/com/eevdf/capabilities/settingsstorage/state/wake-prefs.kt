package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences

/**
 * Preferences of the scheduled-wake feature (`task-wake`), set on Settings →
 * platform → alarm.
 *
 *   • Re-arm after reboot — ON (default): the boot receiver puts every still-future
 *     wake back into AlarmManager, so a wake survives a restart of the phone. OFF:
 *     nothing is re-armed at boot; the wakes are re-armed the next time the app is
 *     opened. Missed wakes (their time passed while the phone was off) are reported
 *     either way — this switch never silences them.
 */
object WakePrefs {

    private const val PREFS_NAME = "wake_prefs"
    private const val KEY_REARM_ON_BOOT = "rearm_on_boot"
    private const val KEY_CLASS_WAKE_DEADLINE = "class_wake_deadline"
    private const val KEY_CLASS_WAKE_REALTIME = "class_wake_realtime"
    private const val KEY_LINUX_RULE_SCHEDULED = "linux_rule_scheduled_wake"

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
