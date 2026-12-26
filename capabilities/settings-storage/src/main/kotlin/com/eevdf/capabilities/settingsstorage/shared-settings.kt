package com.eevdf.capabilities.settingsstorage

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.SettingId
import com.eevdf.capabilities.settingsstorage.contract.SettingsCatalog
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The settings of this device for whoever syncs them, over bus v2 (7.77.1). The sync never opens a settings file itself.
 *
 *  • `settings-storage/settings.read`: every synced setting set here (its [SettingId] and its value as [SettingText]), `at:<id>` = when it was
 *    last changed, and `type` and `model` of this device.
 *  • `settings-storage/settings.apply`: put these values in use; `had:<id>` is the value the sender decided on. Answers with the ones that
 *    really are in use.
 *  • `multicast/settings/changed`: a setting changed. A hint without content: the truth is `shared`.
 */
class SharedSettingsResponder(private val appContext: Context, private val clock: Clock, net: CoreRouter) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val port = net.port(Node("settings-storage", "shared-settings.kt"))
    private val ids = SettingId(
        type = if (appContext.resources.configuration.smallestScreenWidthDp >= TABLET_DP) "tablet" else "phone", model = Build.MODEL,
    )
    /** When each setting was last changed here. Of this device only: TEMPORARY in the catalog. */
    private val moments = prefs("setting_moments")

    /** Android keeps listeners weakly: they are held here. */
    private val listeners = HashMap<String, SharedPreferences.OnSharedPreferenceChangeListener>()
    private var soon: Job? = null

    init {
        net.serve(SHARED, "shared-settings.kt", EndpointHandler<Unit, Fields> { withContext(Dispatchers.IO) { listen(); shared() } })
        net.serve(USE, "shared-settings.kt", EndpointHandler<Fields, Fields> { withContext(Dispatchers.IO) { use(it) } })
    }

    /** From the first question on, so nothing is watched on a device that does not sync. */
    @Synchronized private fun listen() {
        for (file in files()) if (file !in listeners) {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                val id = key?.let { ids.of(file, it) } ?: return@OnSharedPreferenceChangeListener
                moments.edit().putLong(id, clock.nowEpochMillis()).apply()
                announceSoon()
            }
            listeners[file] = listener
            prefs(file).registerOnSharedPreferenceChangeListener(listener)
        }
    }

    /** Once per burst: a page may save many settings together. */
    @Synchronized private fun announceSoon() {
        soon?.cancel()
        soon = scope.launch { delay(QUIET_MS); port.multicast(Multicasts.SETTINGS_CHANGED, Fields.EMPTY) }
    }

    private fun shared(): Fields {
        val out = ArrayList<Pair<String, Any>>()
        for (file in files()) for ((key, value) in prefs(file).all) if (value != null) ids.of(file, key)?.let { out += it to SettingText.write(value) }
        for ((id, at) in moments.all) if (at is Long) out += "at:$id" to at
        out += "type" to ids.type
        out += "model" to ids.model
        return Fields.of(*out.toTypedArray())
    }

    /**
     * Left out: a sound file this device does not have (tried again later), and a setting that was changed here while the sender was
     * deciding (the change is announced, so it is compared again).
     */
    private fun use(wanted: Fields): Fields {
        val used = ArrayList<Pair<String, Any>>()
        for ((file, all) in wanted.names.filter { ids.fits(it) }.groupBy { SettingId.file(it) }) {
            val now = prefs(file).all
            val editor = prefs(file).edit()
            val done = ArrayList<String>()
            for (id in all) {
                val key = SettingId.key(id)
                val value = SettingText.read(wanted.string(id))
                if (now[key]?.let { SettingText.write(it) }.orEmpty() != wanted.stringOr("had:$id", "")) continue
                if (SettingId.path(id) in SettingsCatalog.SOUND_FILES && !canOpen(value as? String)) continue
                when (value) {
                    null -> editor.remove(key)
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, value.map { it.toString() }.toSet())
                    else -> editor.putString(key, value.toString())
                }
                done += id
            }
            if (editor.commit()) done.forEach { used += it to true } else Log.w("SharedSettings", "$file could not be saved")
        }
        return Fields.of(*used.toTypedArray())
    }

    private fun canOpen(uri: String?): Boolean {
        if (uri.isNullOrEmpty() || "://" !in uri) return true
        return try { appContext.contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false } catch (_: Exception) { false }
    }

    private fun files(): List<String> {
        val found = File(appContext.applicationInfo.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }
        return (found + SettingsCatalog.FILES.keys).distinct().filter { SettingsCatalog.isBackedUp(it) && it != "sync_options" }
    }

    private fun prefs(file: String) = appContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    private companion object {
        val SHARED = Address("settings-storage", "settings.read")
        val USE = Address("settings-storage", "settings.apply")
        const val QUIET_MS = 500L
        const val TABLET_DP = 600
    }
}
