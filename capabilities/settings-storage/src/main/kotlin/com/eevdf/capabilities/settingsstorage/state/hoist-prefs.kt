package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences
import com.eevdf.capabilities.settingsstorage.contract.HoistLevel

/**
 * Settings → core → system config → hoist level. Read by `task-list-screen` when it orders the Schedule tab;
 * written by `settings-screens`. Default is [HoistLevel.ROOT].
 */
object HoistPrefs {

    private const val PREFS_NAME = "system_config_prefs"
    private const val KEY_HOIST_LEVEL = "hoist_level"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLevel(ctx: Context): HoistLevel =
        HoistLevel.fromLabel(prefs(ctx).getString(KEY_HOIST_LEVEL, null))

    fun setLevel(ctx: Context, level: HoistLevel) {
        prefs(ctx).edit().putString(KEY_HOIST_LEVEL, level.label).apply()
    }

    /**
     * Calls [listener] after any system-config setting changes. SharedPreferences holds listeners weakly, so
     * the caller must keep a reference to [listener] for as long as it wants to hear.
     */
    fun registerChangeListener(ctx: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(ctx).registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(ctx: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(ctx).unregisterOnSharedPreferenceChangeListener(listener)
    }
}
