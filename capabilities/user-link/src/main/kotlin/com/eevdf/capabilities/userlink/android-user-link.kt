package com.eevdf.capabilities.userlink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.contracts.AlarmRingingQuery
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics

/**
 * Builds the controller for this process. The one place that touches Android for this capability: the phone's global
 * settings as the [LinkStore], a SharedPreferences switch as the [LinkPrefs], this Android user's id and name.
 */
fun createUserLinkController(
    context: Context,
    bus: EventBus,
    clock: Clock,
    ringingQuery: AlarmRingingQuery,
): UserLinkController {
    val app = context.applicationContext
    val userId = android.os.Process.myUid() / 100_000
    val sp = app.getSharedPreferences("eevdf_user_link", Context.MODE_PRIVATE)
    val controller = UserLinkController(
        bus = bus,
        clock = clock,
        scope = UserLinkController.defaultScope(),
        store = AndroidLinkStore(app),
        myUserId = userId,
        userName = { "${Build.MODEL} · user $userId" },
        prefs = object : LinkPrefs {
            override var enabled: Boolean
                get() = sp.getBoolean("enabled", false)
                set(value) { sp.edit().putBoolean("enabled", value).apply() }
        },
        ringingNow = { runCatching { ringingQuery.ringingAlarm() }.getOrNull() },
        foreground = foregroundCheck(app, bus),
    )
    // The platform says when this Android user goes to the foreground or the background; the ring order uses it.
    try {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                trackedForeground = intent?.action == Intent.ACTION_USER_FOREGROUND
                controller.notifyPresenceChanged()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_FOREGROUND)
            addAction(Intent.ACTION_USER_BACKGROUND)
        }
        app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    } catch (_: Exception) {
        // Without it the order is still right at the moment of a ring: the foreground check is live, only the hint the other users read can be late.
    }
    return controller
}

/** What the platform's user-switch broadcasts last said about this process's user (null = nothing yet). */
@Volatile private var trackedForeground: Boolean? = null

/**
 * Is this Android user in the foreground right now?
 *  1. Android 14 and newer: `UserManager.isUserForeground`.
 *  2. Older (Android 12, 13): the current user is asked of the platform by name (the call is hidden) and compared with
 *     this process's user.
 *  3. If that is refused: what the user-switch broadcasts last said.
 *  4. Last: "the app is on screen", true only while the app is open.
 */
private fun foregroundCheck(app: Context, bus: EventBus): () -> Boolean {
    val um = app.getSystemService(Context.USER_SERVICE) as? android.os.UserManager
    val me = android.os.Process.myUid() / 100_000
    return {
        var answer: Boolean? = null
        if (Build.VERSION.SDK_INT >= 34 && um != null) {
            answer = try { um.isUserForeground } catch (_: Exception) { null }
        }
        if (answer == null) {
            val current = try {
                Class.forName("android.app.ActivityManager").getMethod("getCurrentUser").invoke(null) as? Int
            } catch (_: Throwable) {
                null
            }
            answer = if (current != null) current == me else trackedForeground
        }
        answer ?: (bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true)
    }
}

/**
 * [LinkStore] on the real `Settings.Global`. Reading needs no permission; writing needs `WRITE_SECURE_SETTINGS`, which
 * the system never offers to the person: it is granted over adb, once for each Android user the app runs in.
 */
internal class AndroidLinkStore(context: Context) : LinkStore {
    private val context = context.applicationContext
    private val resolver get() = context.contentResolver

    @Volatile override var lastError: String? = null
        private set

    override fun get(key: String): String? = try {
        Settings.Global.getString(resolver, key)
    } catch (e: Exception) {
        lastError = describe(e)
        null
    }

    override fun put(key: String, value: String): Boolean = try {
        val ok = Settings.Global.putString(resolver, key, value)
        if (!ok) lastError = "The system refused to write the setting"
        ok
    } catch (e: Exception) {
        lastError = describe(e)
        false
    }

    override fun writeProblem(): String? {
        if (context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED) return null
        val user = android.os.Process.myUid() / 100_000
        return "Cross-user cards need a one-time permission for this Android user (user $user). On a computer with adb run:\n" +
            "adb shell pm grant --user $user ${context.packageName} $PERMISSION"
    }

    override fun observe(onChange: () -> Unit): () -> Unit {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        // All global settings: they change rarely, and a wake-up costs one cheap read.
        resolver.registerContentObserver(Settings.Global.CONTENT_URI, true, observer)
        return {
            try {
                resolver.unregisterContentObserver(observer)
            } catch (_: Exception) {
            }
        }
    }

    private fun describe(e: Exception) = "${e.javaClass.simpleName}: ${(e.message ?: "").take(120)}"

    private companion object {
        const val PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"
    }
}

/**
 * The Dismiss button of the notification that rings for a wake held by another Android user: answers that wake's card
 * with Dismiss, over the link, and silences it here. The controller is reached through the process's one instance.
 */
class UserLinkActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == UserLinkController.ACTION_DISMISS_RING) UserLinkController.current?.dismissRingFromNotification()
    }
}
