package com.eevdf.capabilities.userlink

import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.contracts.AlarmRingingQuery
import com.eevdf.kernel.eventbus.EventBus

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
    return UserLinkController(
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
    )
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
