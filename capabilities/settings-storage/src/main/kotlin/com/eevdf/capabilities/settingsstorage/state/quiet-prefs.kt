package com.eevdf.capabilities.settingsstorage.state

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.UserManager

/**
 * "Foreground user" (Settings → platform → alarm).
 *
 *   • OFF (default): the app rings as it always did.
 *   • ON: while this Android user is NOT the one in the foreground, an expired timer, a scheduled wake and a class wake
 *     stay silent to a person — no sound, no vibration, no banner, no full-screen page, no screen wake. Everything the app
 *     does underneath goes on exactly as before: alarms still fire, state still changes, sync and the link between users
 *     still run, so switching back finds the normal state.
 *
 * Saved per Android user (each user has its own preferences). The two capabilities that ring ask [shouldStayQuiet] at
 * the moment they would.
 */
object QuietPrefs {

    private const val PREFS_NAME = "quiet_prefs"
    private const val KEY_FOREGROUND_ONLY = "foreground_user_only"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isForegroundOnly(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_FOREGROUND_ONLY, false)

    fun setForegroundOnly(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_FOREGROUND_ONLY, enabled).apply()
    }

    /**
     * Is THIS Android user the one in the foreground right now? A live check, never remembered. Android 14 and newer answer
     * it; on older versions, or if the answer cannot be had, this says yes — the switch then does nothing, which is safer
     * than silencing the user the person is using.
     */
    fun isForegroundUser(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        return try {
            val um = ctx.applicationContext.getSystemService(Context.USER_SERVICE) as? UserManager ?: return true
            um.isUserForeground
        } catch (e: Exception) {
            true
        }
    }

    /** The one question the ringing capabilities ask: switch on, and this user not in front. */
    fun shouldStayQuiet(ctx: Context): Boolean = isForegroundOnly(ctx) && !isForegroundUser(ctx)
}
