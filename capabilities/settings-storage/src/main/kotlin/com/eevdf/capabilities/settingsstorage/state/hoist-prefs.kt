package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences
import com.eevdf.capabilities.settingsstorage.contract.Hoist
import com.eevdf.capabilities.settingsstorage.contract.HoistDirection

/**
 * Settings → core → system config → hoist level. Read by `task-list-screen` when it orders the Schedule tab;
 * written by `settings-screens`. Default: down, level 0.
 */
object HoistPrefs {

    private const val PREFS_NAME = "system_config_prefs"
    private const val KEY_DIRECTION = "hoist_direction"
    private const val KEY_LEVEL = "hoist_steps"   // not "hoist_level": before 7.87.0 that held a text

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(ctx: Context): Hoist = prefs(ctx).run {
        Hoist(HoistDirection.fromLabel(getString(KEY_DIRECTION, null)), getInt(KEY_LEVEL, 0).coerceIn(Hoist.LEVELS))
    }

    fun set(ctx: Context, hoist: Hoist) {
        prefs(ctx).edit().putString(KEY_DIRECTION, hoist.direction.label).putInt(KEY_LEVEL, hoist.level).apply()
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
