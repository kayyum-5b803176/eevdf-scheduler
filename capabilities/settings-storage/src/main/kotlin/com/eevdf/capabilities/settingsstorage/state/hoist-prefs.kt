package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences

/**
 * How far a deadline / realtime class "hoist" climbs on the Schedule tab.
 *
 *   • [SIBLING] — a DL/RT task only moves to the top of ITS OWN group. The group that holds it keeps the
 *     position its own class earns it among its own siblings (a plain fair group stays where EEVDF put it).
 *   • [ROOT]    — the hoist propagates up through every ancestor: a group that holds an active DL/RT
 *     descendant is hoisted at its own level too, and so is that group's parent, all the way to the top.
 *     Mirrors `TaskRepository.selectNextCgroup`, which already picks this way.
 */
enum class HoistLevel(val label: String) {
    SIBLING("sibling"),
    ROOT("root");

    companion object {
        /** Unknown / stale stored values fall back to [DEFAULT] rather than failing. */
        fun fromLabel(label: String?): HoistLevel = values().firstOrNull { it.label == label } ?: DEFAULT
        val DEFAULT = ROOT
    }
}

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
