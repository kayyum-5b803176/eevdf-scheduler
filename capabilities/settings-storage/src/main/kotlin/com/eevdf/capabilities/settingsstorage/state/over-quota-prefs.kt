package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import com.eevdf.capabilities.settingsstorage.contract.OverQuota

/**
 * Settings → core → system config → over quota. Written by `settings-screens`, read by `task-list-screen` when it orders the Schedule tab.
 * In the same file as [HoistPrefs], so that one's change listener hears this one too.
 */
object OverQuotaPrefs {

    private const val PREFS_NAME = "system_config_prefs"
    private const val KEY = "over_quota"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(ctx: Context): OverQuota = OverQuota.fromLabel(prefs(ctx).getString(KEY, null))

    fun set(ctx: Context, choice: OverQuota) = prefs(ctx).edit().putString(KEY, choice.label).apply()
}
