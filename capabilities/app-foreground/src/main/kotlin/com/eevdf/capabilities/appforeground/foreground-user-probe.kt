package com.eevdf.capabilities.appforeground

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.UserManager
import androidx.core.content.ContextCompat

/**
 * Is THIS Android user the one in the foreground right now? A phone can have several users; each runs its own copy of
 * the app, and only one is in front. There is no public API for this before Android 14, so the answer comes from a
 * ladder, from certain to a guess. It is a live check every time and a "no" is NEVER saved: a saved "background" would
 * go stale the moment the person switches into this user while its process is not running, and would then silence the
 * user who is actually in front.
 *
 *  1. This app has an Activity on screen → yes. Certain: a background user cannot have a visible Activity.
 *  2. Android 14+: `UserManager.isUserForeground`. Authoritative.
 *  3. Android 12 and 13: the platform's current user, asked by name (`ActivityManager.getCurrentUser`, hidden but
 *     long-standing), compared with this process's user. Skipped if a vendor blocks the call.
 *  4. The platform's user-switch broadcasts, but only what this process has heard since it started (they are sent when
 *     the user changes, so a process that started later has heard nothing).
 *  5. Nothing known → yes. The caller then rings, which is the safe side.
 *
 * [check] says which step answered, so a phone that cannot be asked directly shows it in logcat.
 */
internal class ForegroundUserProbe(
    private val app: Application,
    /** Step 1: whether any Activity of this app is started right now ([AppForegroundTracker]'s count). */
    private val appOnScreen: () -> Boolean,
) {
    /** The answer and the step that gave it ("activity", "isUserForeground", "currentUser", "broadcast", "unknown"). */
    data class Answer(val inFront: Boolean, val via: String)

    /** What the user-switch broadcasts last said since this process started; null = nothing heard. Memory only. */
    @Volatile private var heard: Boolean? = null

    private val myUserId = android.os.Process.myUid() / UID_RANGE_PER_USER

    private val getCurrentUser by lazy {
        try {
            Class.forName("android.app.ActivityManager").getMethod("getCurrentUser")
        } catch (e: Throwable) {
            null
        }
    }

    /** Starts listening to the user-switch broadcasts (step 4). Call once, from `Application.onCreate`. */
    fun start() {
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    heard = intent?.action == Intent.ACTION_USER_FOREGROUND
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_FOREGROUND)
                addAction(Intent.ACTION_USER_BACKGROUND)
            }
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (e: Exception) {
            // Step 4 simply never has an answer; the other steps do not depend on it.
        }
    }

    fun check(): Answer {
        if (appOnScreen()) return Answer(true, "activity")

        if (Build.VERSION.SDK_INT >= 34) {
            try {
                val um = app.getSystemService(Context.USER_SERVICE) as? UserManager
                if (um != null) return Answer(um.isUserForeground, "isUserForeground")
            } catch (e: Exception) {
                // fall through to the older ways
            }
        }

        try {
            val current = getCurrentUser?.invoke(null) as? Int
            if (current != null) return Answer(current == myUserId, "currentUser")
        } catch (e: Throwable) {
            // hidden call refused
        }

        heard?.let { return Answer(it, "broadcast") }
        return Answer(true, "unknown")
    }

    private companion object {
        /** Android gives every user a block of this many uids; uid / this = the user id. */
        const val UID_RANGE_PER_USER = 100_000
    }
}
