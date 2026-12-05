package com.eevdf.capabilities.multidevicesync.logic

import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * [GlobalPingStore] on the real `Settings.Global`.
 *
 * Reading needs no permission. Writing needs `WRITE_SECURE_SETTINGS`, a permission the system never offers to the user:
 * it is granted over adb, once for each Android user the app runs in (the grant is per user).
 */
internal class AndroidGlobalPingStore(context: Context) : GlobalPingStore {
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
        return "Sending needs a one-time permission for this Android user (user $user). On a computer with adb run:\n" +
            "adb shell pm grant --user $user ${context.packageName} $PERMISSION"
    }

    override fun observe(onChange: () -> Unit): () -> Unit {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        // All global settings, descendants included: they change rarely, and a wake-up costs one cheap read.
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
