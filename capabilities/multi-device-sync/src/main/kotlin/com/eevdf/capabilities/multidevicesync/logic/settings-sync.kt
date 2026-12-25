package com.eevdf.capabilities.multidevicesync.logic

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.SettingReach
import com.eevdf.capabilities.settingsstorage.contract.SettingsCatalog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What this profile syncs (7.77.0). Kept with the app's settings, so a backup holds it; never synced itself. */
internal class SyncOptions(context: Context) {
    private val prefs = context.getSharedPreferences("sync_options", Context.MODE_PRIVATE)
    fun has(what: String): Boolean = prefs.getBoolean(what, true)
    fun chosen(): Set<String> = ALL.filterTo(LinkedHashSet()) { has(it) }
    fun choose(chosen: Set<String>) = prefs.edit().apply { for (w in ALL) putBoolean(w, w in chosen) }.apply()

    companion object {
        const val TASKS = "Tasks"
        const val SETTINGS = "Settings"
        const val MENU = "Menu"
        val ALL = listOf(TASKS, SETTINGS, MENU)
    }
}

/**
 * Keeps the app's settings and the shared table (`shared_setting`, which every device already syncs) in step (7.77.0). What to do is
 * decided by [SettingsMerge]; which device a setting fits, by [SettingsCatalog]. All values are stored on every device; one that is only
 * for another type or model is simply not used here.
 */
internal class SettingsSync(
    private val appContext: Context,
    private val options: SyncOptions,
    private val scope: CoroutineScope,
    /** The coordinator's one lock: the shared table is never written during a sync or a restore. */
    private val lock: Mutex,
    private val database: () -> SyncDb,
    private val place: () -> String,
    private val enabled: () -> Boolean,
    private val now: () -> Long,
    /** Something was shared: send it. */
    private val sendSoon: () -> Unit,
) {
    private val state = appContext.getSharedPreferences("settings_sync_state", Context.MODE_PRIVATE)
    private val type = if (appContext.resources.configuration.smallestScreenWidthDp >= TABLET_DP) "tablet" else "phone"

    /** Android keeps listeners weakly: they are held here. */
    private val listeners = HashMap<String, SharedPreferences.OnSharedPreferenceChangeListener>()
    private var soon: Job? = null

    /** Called when sync starts or is switched on, and after every merge or restore that brought settings. */
    fun check() { scope.launch { listen(); reconcile() } }

    @Synchronized private fun listen() {
        for (file in files()) if (file !in listeners) {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                val id = key?.let { idOf(file, it) } ?: return@OnSharedPreferenceChangeListener
                // The moment of the change, so the newer one can win even when it is shared much later.
                state.edit().putLong(CHANGED + id, now()).apply()
                soon?.cancel()
                soon = scope.launch { delay(QUIET_MS); reconcile() }
            }
            listeners[file] = listener
            prefs(file).registerOnSharedPreferenceChangeListener(listener)
        }
    }

    private suspend fun reconcile() {
        if (!enabled()) return
        val sent = lock.withLock {
            try { step() } catch (e: Exception) { Log.w(TAG, "settings were not compared; the next change or sync tries again", e); false }
        }
        if (sent) sendSoon()
    }

    private fun step(): Boolean {
        val db = database()
        val rows = db.queryRows("SELECT k, v FROM shared_setting").mapNotNull { row(it["k"].toString(), it["v"]?.toString()) }
        val all = state.all
        val since = state.getLong(SINCE, 0L)
        val time = now()
        val agreed = all.strip<String>(AGREED)
        val mine = here()
        val plan = SettingsMerge.plan(
            here = mine, agreed = agreed, shared = SettingsMerge.shared(rows), changedAt = all.strip(CHANGED),
            first = since == 0L, now = time, fits = ::fits,
        )
        val used = use(plan.use)
        db.transaction {
            for ((id, s) in plan.share) put(db, "$CHANGE|$id", s.at, s.value)
            for ((id, value) in plan.offer) put(db, "$OFFER|$time|${place()}|$id", time, value)
        }
        // Only after the table has it. If the app dies in between, the same step is simply done again.
        val editor = state.edit()
        if (since == 0L) editor.putLong(SINCE, time)
        for ((id, value) in plan.agreed + used) { editor.putString(AGREED + id, value); if (id !in plan.share) editor.remove(CHANGED + id) }
        // Could not be used (a sound file that is not here): what this device has stays its own and is not sent as a change.
        for (id in plan.use.keys - used.keys) if (id !in agreed) editor.putString(AGREED + id, mine[id].orEmpty())
        editor.commit()
        if (used.isNotEmpty()) Log.i(TAG, "${used.size} settings came from another device")
        return plan.share.isNotEmpty() || plan.offer.isNotEmpty()
    }

    // ── The settings on this device ───────────────────────────────────────────

    private fun files(): List<String> {
        val found = File(appContext.applicationInfo.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }
        return (found + SettingsCatalog.FILES.keys).distinct().filter { SettingsCatalog.isBackedUp(it) && it != "sync_options" }
    }

    private fun prefs(file: String) = appContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    /** `scope|file/key`, or null for a setting that is never synced. */
    private fun idOf(file: String, key: String): String? = when (SettingsCatalog.reachOf(file, key)) {
        SettingReach.ALL -> "all|$file/$key"
        SettingReach.SAME_TYPE -> "type=$type|$file/$key"
        SettingReach.SAME_MODEL -> "model=${Build.MODEL}|$file/$key"
        SettingReach.NOWHERE -> null
    }

    /** Is it for this device, still a synced setting in this version, and chosen? */
    private fun fits(id: String): Boolean {
        val path = id.substringAfter('|')
        if (idOf(path.substringBefore('/'), path.substringAfter('/')) != id) return false
        return options.has(if (path in SettingsCatalog.MENU) SyncOptions.MENU else SyncOptions.SETTINGS)
    }

    private fun here(): Map<String, String> {
        val out = HashMap<String, String>()
        for (file in files()) for ((key, value) in prefs(file).all) if (value != null) idOf(file, key)?.let { out[it] = SettingText.write(value) }
        return out
    }

    /** Puts [wanted] in use; returns the ones that really are. A sound file this device does not have is left out and tried again later. */
    private fun use(wanted: Map<String, String>): Map<String, String> {
        val out = HashMap<String, String>()
        for ((file, ids) in wanted.keys.groupBy { it.substringAfter('|').substringBefore('/') }) {
            val editor = prefs(file).edit()
            val done = HashMap<String, String>()
            for (id in ids) {
                val key = id.substringAfter('|').substringAfter('/')
                val text = wanted.getValue(id)
                if ("$file/$key" in SettingsCatalog.SOUND_FILES && !canOpen(SettingText.read(text) as? String)) continue
                when (val v = SettingText.read(text)) {
                    null -> editor.remove(key)
                    is Boolean -> editor.putBoolean(key, v)
                    is Int -> editor.putInt(key, v)
                    is Long -> editor.putLong(key, v)
                    is Float -> editor.putFloat(key, v)
                    is Set<*> -> editor.putStringSet(key, v.map { it.toString() }.toSet())
                    else -> editor.putString(key, v.toString())
                }
                done[id] = text
            }
            if (editor.commit()) out += done
        }
        return out
    }

    private fun canOpen(uri: String?): Boolean {
        if (uri.isNullOrEmpty() || "://" !in uri) return true
        return try { appContext.contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false } catch (_: Exception) { false }
    }

    // ── The shared table ──────────────────────────────────────────────────────

    private fun put(db: SyncDb, k: String, at: Long, value: String) =
        db.exec("INSERT OR REPLACE INTO shared_setting(k, v) VALUES(?, ?)", listOf(k, MiniJson.write(listOf(at, value))))

    /** The table also holds the sync's own options; those keys look different and are not ours. */
    private fun row(k: String, v: String?): SettingsMerge.Row? {
        val change = k.startsWith("$CHANGE|")
        if (!change && !k.startsWith("$OFFER|")) return null
        val parts = k.split('|', limit = if (change) 2 else 4)
        val cell = try { MiniJson.parse(v.orEmpty()) as? List<*> } catch (_: Exception) { null } ?: return null
        val shared = SettingsMerge.Shared(cell.getOrNull(1) as? String ?: return null, (cell[0] as? Number)?.toLong() ?: return null)
        return if (change) SettingsMerge.Row(parts[1], shared, null, 0L)
        else if (parts.size < 4) null else SettingsMerge.Row(parts[3], shared, parts[2], parts[1].toLongOrNull() ?: return null)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> Map<String, *>.strip(prefix: String): Map<String, T> =
        filterKeys { it.startsWith(prefix) }.entries.associate { (k, v) -> k.removePrefix(prefix) to v as T }

    private companion object {
        const val TAG = "SettingsSync"
        const val CHANGE = "set"
        const val OFFER = "offer"
        const val AGREED = "agreed|"
        const val CHANGED = "changed|"
        const val SINCE = "since"
        const val QUIET_MS = 500L
        const val TABLET_DP = 600
    }
}
