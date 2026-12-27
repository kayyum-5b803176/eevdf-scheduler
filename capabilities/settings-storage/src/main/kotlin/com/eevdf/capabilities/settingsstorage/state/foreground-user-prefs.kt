package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences

/**
 * "Foreground user" (Settings → platform → alarm).
 *
 *   • OFF: the app rings also while another user of the phone is in front, and no extra check runs.
 *   • ON (default since 7.83.0): while this Android user is NOT the one in the foreground, an expired timer and a wake (scheduled or class) stay
 *     silent to a person — no sound, no vibration, no banner, no full-screen page — the same quiet way a phone that is not
 *     the one in use stays in multi-device Handover. Everything underneath goes on exactly as before: alarms still fire,
 *     state still changes, sync still runs, so switching back finds the normal state.
 *
 * Saved per Android user (every user has its own preferences), so it is switched off in each user that should always ring.
 * Only the preference lives here. The question "is this user in front?" is answered by `app-foreground` over the bus
 * (the `app-foreground/user.check` endpoint); `alarm-ringer` and `task-wake` ask it only when this is on.
 */
object ForegroundUserPrefs {

    private const val PREFS_NAME = "foreground_user_prefs"
    private const val KEY_ENABLED = "foreground_user_only"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ENABLED, true)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}
