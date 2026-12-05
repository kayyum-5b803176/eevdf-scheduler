package com.eevdf.capabilities.settingsstorage.state

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
 * Works on Android 12 and newer. Saved per Android user (each user has its own preferences). The two capabilities that ring ask [shouldStayQuiet] at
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

    /** What the platform last told this process about its user (null = nothing yet). See [startTracking]. */
    @Volatile private var tracked: Boolean? = null
    @Volatile private var tracking = false

    /**
     * Starts listening to the platform's "this user went to the foreground / background" broadcasts. Call once when the
     * process starts. It is the last resort of [isForegroundUser] on Android 13 and older, for a phone where the current
     * user cannot be asked directly.
     */
    @Synchronized
    fun startTracking(ctx: Context) {
        if (tracking) return
        tracking = true
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    tracked = intent?.action == Intent.ACTION_USER_FOREGROUND
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_FOREGROUND)
                addAction(Intent.ACTION_USER_BACKGROUND)
            }
            ctx.applicationContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } catch (e: Exception) {
            tracking = false
        }
    }

    /** The user in front, asked of the platform by name (the call exists since Android 4.2 but is hidden); null if refused. */
    private fun currentUserId(): Int? = try {
        Class.forName("android.app.ActivityManager").getMethod("getCurrentUser").invoke(null) as? Int
    } catch (e: Throwable) {
        null
    }

    /**
     * Is THIS Android user the one in the foreground right now?
     *  1. Android 14 and newer: `UserManager.isUserForeground`.
     *  2. Older (Android 12, 13): the current user is asked of the platform and compared with this process's user.
     *  3. If the platform refuses that: what the user-switch broadcasts last said ([startTracking]).
     *  4. If nothing is known: yes. The switch then does nothing, which is safer than silencing the user the person is using.
     */
    fun isForegroundUser(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                val um = ctx.applicationContext.getSystemService(Context.USER_SERVICE) as? UserManager
                if (um != null) return um.isUserForeground
            } catch (e: Exception) {
                // fall through to the older ways
            }
        }
        val me = android.os.Process.myUid() / 100_000
        currentUserId()?.let { return it == me }
        return tracked ?: true
    }

    /** The one question the ringing capabilities ask: switch on, and this user not in front. */
    fun shouldStayQuiet(ctx: Context): Boolean = isForegroundOnly(ctx) && !isForegroundUser(ctx)
}
