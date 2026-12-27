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
import com.eevdf.kernel.network.toSyncRemoteApplied
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the `setting` table and the settings files the same (7.81.0). The table is what counts: it is what other devices and a backup
 * bring. The files are its copy in memory: a screen reads a setting while it draws, when no database may be asked.
 *
 *  • A setting changed here: its row is written at once, without waiting for more, and `settings/changed` tells the sync there is something to send.
 *  • Rows came from another device or a backup (`merged-data/changed`): they are put in use here.
 *
 * Between a tap and its row the change is marked in `setting_unsaved`, so one that was cut off (the app was stopped in that moment) is
 * written at the next start instead of being taken for an old value.
 */
class SettingKeeper(private val appContext: Context, private val clock: Clock, private val table: SettingDao, net: CoreRouter) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val port = net.port(Node("settings-storage", FILE))
    private val ids = SettingId(
        type = if (appContext.resources.configuration.smallestScreenWidthDp >= TABLET_DP) "tablet" else "phone", model = Build.MODEL,
    )
    private val unsaved = prefs("setting_unsaved")
    private val options = prefs(OPTIONS)
    private val oneAtATime = Mutex()

    /** What this class itself has just put in a file, so that is not taken for a change of the person. */
    private val putHere = ConcurrentHashMap<String, String>()

    /** Android keeps listeners weakly: they are held here. */
    private val listeners = HashMap<String, SharedPreferences.OnSharedPreferenceChangeListener>()
    private val optionsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> settle() }

    init {
        for (file in files()) watch(file)
        options.registerOnSharedPreferenceChangeListener(optionsListener)
        net.serve(MERGED, FILE, EndpointHandler<Fields, Unit> { f -> if (TABLE in f.toSyncRemoteApplied().tables || f.missedCopies > 0) settle() })
        net.subscribe(Multicasts.MERGED_DATA_CHANGED, MERGED)
        settle()
    }

    private fun watch(file: String) {
        val prefs = prefs(file)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            val id = key?.let { ids.of(file, it) } ?: return@OnSharedPreferenceChangeListener
            val value = prefs.all[key]?.let { SettingText.write(it) }.orEmpty()
            if (putHere.remove(id) == value) return@OnSharedPreferenceChangeListener
            unsaved.edit().putLong(id, clock.nowEpochMillis()).apply()
            settle()
        }
        listeners[file] = listener
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    /** Returns at once. */
    private fun settle() { scope.launch { oneAtATime.withLock { try { makeSame() } catch (e: Exception) { Log.e(TAG, "settings were not saved; the next change or start tries again", e) } } } }

    private suspend fun makeSame() {
        val marks = longs(unsaved)
        val here = HashMap<String, String>()
        for (file in files()) for ((key, value) in prefs(file).all) if (value != null) ids.of(file, key)?.let { here[it] = SettingText.write(value) }
        val rows = table.all().associate { "${it.reach}|${it.name}" to SettingPlan.Row(it.value, it.changedAt) }
        val moments = longs(prefs(OLD_MOMENTS))
        val plan = SettingPlan.of(here.filterKeys(::takesPart), rows.filterKeys(::takesPart), marks.filterKeys(::takesPart), moments)

        if (plan.save.isNotEmpty()) table.put(plan.save.map { (id, row) -> Setting(SettingId.path(id), id.substringBefore('|'), row.value, row.changedAt) })
        // Only after the table has it. A setting tapped again in the meantime keeps its newer mark.
        val done = unsaved.edit()
        for (id in plan.settled) if (unsaved.getLong(id, 0L) == marks[id]) done.remove(id)
        done.apply()
        if (moments.isNotEmpty()) prefs(OLD_MOMENTS).edit().clear().apply()
        for ((file, all) in plan.use.keys.groupBy { SettingId.file(it) }) use(file, all.associateWith { plan.use.getValue(it) })

        if (plan.save.isNotEmpty()) port.multicast(Multicasts.SETTINGS_CHANGED, Fields.EMPTY)
    }

    /** Left out: a sound file this device does not have (tried again later), and a setting tapped in this very moment. */
    private fun use(file: String, wanted: Map<String, String>) {
        val prefs = prefs(file)
        val editor = prefs.edit()
        for ((id, text) in wanted) {
            val key = SettingId.key(id)
            val value = SettingText.read(text)
            if (id in unsaved.all || SettingId.path(id) in SettingsCatalog.SOUND_FILES && !canOpen(value as? String)) continue
            putHere[id] = text
            when (value) {
                null -> editor.remove(key)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.map { it.toString() }.toSet())
                else -> editor.putString(key, value.toString())
            }
        }
        if (!editor.commit()) Log.w(TAG, "$file could not be saved")
    }

    /** For this device, and of a part that this profile syncs. A part that is off stays marked and is compared when it is on again. */
    private fun takesPart(id: String): Boolean = ids.fits(id) && options.getBoolean(if (SettingId.path(id) in SettingsCatalog.MENU) "Menu" else "Settings", true)

    private fun canOpen(uri: String?): Boolean {
        if (uri.isNullOrEmpty() || "://" !in uri) return true
        return try { appContext.contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false } catch (_: Exception) { false }
    }

    private fun files(): List<String> {
        val found = File(appContext.applicationInfo.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }
        return (found + SettingsCatalog.FILES.keys).distinct().filter { SettingsCatalog.isBackedUp(it) && it != OPTIONS }
    }

    private fun longs(prefs: SharedPreferences): Map<String, Long> = prefs.all.entries.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()

    private fun prefs(file: String) = appContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    private companion object {
        const val FILE = "setting-keeper.kt"
        const val TAG = "SettingKeeper"
        const val TABLE = "setting"
        /** What this profile syncs; written by the sync page. */
        const val OPTIONS = "sync_options"
        /** Until 7.80.6: when each setting was changed here. Read once, for the first rows. */
        const val OLD_MOMENTS = "setting_moments"
        const val TABLET_DP = 600
        val MERGED = Address("settings-storage", "merged-data.changed")
    }
}
