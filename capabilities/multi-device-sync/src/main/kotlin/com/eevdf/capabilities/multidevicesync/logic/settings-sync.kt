package com.eevdf.capabilities.multidevicesync.logic

import android.content.Context
import android.util.Log
import com.eevdf.capabilities.settingsstorage.contract.SettingId
import com.eevdf.capabilities.settingsstorage.contract.SettingsCatalog
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
 * decided by [SettingsMerge]. The settings themselves belong to settings-storage, which is asked over bus v2 (7.77.1): this class opens
 * no settings file. All values are stored on every device; one that is only for another type or model is simply not used here.
 */
internal class SettingsSync(
    appContext: Context,
    net: CoreRouter,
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
    /** What was last agreed on with the others: the sync's own notes, not a setting. */
    private val state = appContext.getSharedPreferences("settings_sync_state", Context.MODE_PRIVATE)
    private val port = net.port(Node("multi-device-sync", LogicSwitch.FOLDER, "settings-sync.kt"))

    init {
        // A hint: the settings are read again every time, so a missed copy is made good by the next one or the next start.
        net.serve(CHANGED_HERE, "settings-sync.kt", EndpointHandler<Fields, Unit> { _ -> check() })
        net.subscribe(Multicasts.SETTINGS_CHANGED, CHANGED_HERE)
    }

    /** Called when a setting changed here, when sync starts or is switched on, and after every merge or restore that brought settings. */
    fun check() { scope.launch { reconcile() } }

    private suspend fun reconcile() {
        if (!enabled()) return
        val sent = lock.withLock {
            try { step() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w(TAG, "settings were not compared; the next change or sync tries again", e); false
            }
        }
        if (sent) sendSoon()
    }

    private suspend fun step(): Boolean {
        val here = ask(SHARED, Unit)
        val ids = SettingId(here.string("type"), here.string("model"))
        val mine = here.names.filter { ids.fits(it) }.associateWith { here.string(it) }
        // Changes noted by 7.77.0 itself still count; a newer moment from settings-storage replaces them.
        val changedAt = state.all.strip<Long>(CHANGED) + here.names.filter { it.startsWith(AT) }.associate { it.removePrefix(AT) to here.long(it) }

        val db = database()
        val rows = db.queryRows("SELECT k, v FROM shared_setting").mapNotNull { row(it["k"].toString(), it["v"]?.toString()) }
        val since = state.getLong(SINCE, 0L)
        val time = now()
        val agreed = state.all.strip<String>(AGREED)
        val plan = SettingsMerge.plan(
            here = mine, agreed = agreed, shared = SettingsMerge.shared(rows), changedAt = changedAt, first = since == 0L, now = time,
            fits = { ids.fits(it) && options.has(if (SettingId.path(it) in SettingsCatalog.MENU) SyncOptions.MENU else SyncOptions.SETTINGS) },
        )
        val used = if (plan.use.isEmpty()) emptyMap() else {
            val wanted = plan.use.entries.flatMap { (id, value) -> listOf(id to value, "$HAD$id" to mine[id].orEmpty()) }
            val answer = ask(USE, Fields.of(*wanted.toTypedArray()))
            plan.use.filterKeys { it in answer.names }
        }
        db.transaction {
            for ((id, s) in plan.share) put(db, "$CHANGE|$id", s.at, s.value)
            for ((id, value) in plan.offer) put(db, "$OFFER|$time|${place()}|$id", time, value)
        }
        // Only after the table has it. If the app dies in between, the same step is simply done again.
        val editor = state.edit()
        if (since == 0L) editor.putLong(SINCE, time)
        for ((id, value) in plan.agreed + used) { editor.putString(AGREED + id, value); editor.remove(CHANGED + id) }
        // Could not be used (a sound file that is not here): what this device has stays its own and is not sent as a change.
        for (id in plan.use.keys - used.keys) if (id !in agreed) editor.putString(AGREED + id, mine[id].orEmpty())
        editor.commit()
        if (used.isNotEmpty()) Log.i(TAG, "${used.size} settings came from another device")
        return plan.share.isNotEmpty() || plan.offer.isNotEmpty()
    }

    private suspend fun <Req> ask(to: Address, request: Req): Fields {
        val reply = port.call<Req, Fields>(to, request)
        return reply.orNull() ?: error("$to did not answer: $reply")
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
        const val AT = "at:"
        const val HAD = "had:"
        val SHARED = Address("settings-storage", "settings.read")
        val USE = Address("settings-storage", "settings.apply")
        val CHANGED_HERE = Address("multi-device-sync", LogicSwitch.FOLDER, "settings.changed")
    }
}
