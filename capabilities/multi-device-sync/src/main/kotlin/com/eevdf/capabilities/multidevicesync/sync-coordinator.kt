package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.eventbus.ForegroundClaimResult
import android.content.Context
import android.net.Uri
import android.os.Build
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import com.eevdf.kernel.eventbus.SyncPhase
import com.eevdf.kernel.eventbus.SyncRemoteApplied
import com.eevdf.kernel.eventbus.SyncStatus
import com.eevdf.kernel.network.ConnectionSource
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.SlotBoard
import com.eevdf.kernel.network.toFields
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Decides WHEN to sync and reports what happened. The merging itself is
 * `engine/` ([EngineLine] asks, 7.79.4); the card and one full pass are behind `folder/` ([FolderLine] asks, 7.79.3).
 *
 * ── Everything arrives and leaves on the bus (rule 3) ────────────────────────
 *
 *   IN   task.changed             → write my changes out (debounced)
 *        screen.changed (v2)      → true: full sync now ("app open — data synced")
 *                                   false: write my changes out NOW, before the
 *                                   user switches Android user and this process
 *                                   may be frozen or killed
 *        full-sync.start (v2)     → full sync now (toolbar icon, settings button)
 *        full-sync.stop (v2)      → finish, then nothing more until the app starts again (shutdown)
 *        backup.apply (v2)        → restore through the merge engine
 *        safety-copies.read (v2)  → list of safety copies
 *
 *   OUT  sync-status.changed (v2)         merged-data.changed (v2)
 *        sync-news.changed (v2)
 *
 * No other capability imports this class. task-list-screen used to call
 * `MultiUserSyncManager` directly (flagged debt since v6.10.8); that
 * dependency is gone.
 *
 * ── One operation at a time ──────────────────────────────────────────────────
 *
 * A single [Mutex] serialises every sync, restore and safety copy. This is
 * requirement 5 ("no conflict between sync and backup") in one line: they
 * cannot overlap, and both are the same kind of thing anyway — rows merged
 * into the live database.
 *
 * ── Bus handlers return immediately ──────────────────────────────────────────
 *
 * The bus gives a handler 5 seconds before it treats the capability as hung.
 * A first sync of a large history takes longer, so every handler below only
 * *starts* work on this object's own scope and returns.
 *
 * Constructed once by composition (an injected @Singleton, not a global
 * `object` — see ADDING_A_FEATURE.md) and created eagerly at app start.
 */
class SyncCoordinator(
    context: Context,
    @Suppress("UNUSED_PARAMETER") bus: EventBus,
    private val net: CoreRouter,
    private val clock: Clock,
    /** Who can reach other devices is plugged into `sync.connection`. */
    slots: SlotBoard,
    /** The bytes of a connection, whoever holds it; the one thing that is not a message. */
    connections: Set<ConnectionSource>,
) {
    /** What a user wants done, at join time, with rows only this user has. */
    enum class JoinMode { KEEP_MINE, GROUP_ONLY }

    data class Member(val name: String, val isMe: Boolean, val lastWriteMs: Long, val bytes: Long)

    /** Everything the settings screen shows. Collected as a flow; never polled. */
    data class UiState(
        val enabled: Boolean = false,
        val joined: Boolean = false,
        val folderLabel: String? = null,
        /** The folder inside the app instead of one on the card. */
        val ownFolder: Boolean = false,
        /** The other users of this phone and when each last exchanged with this one. */
        val users: Map<Int, Long> = emptyMap(),
        val phase: SyncPhase = SyncPhase.DISABLED,
        val message: String? = null,
        val waiting: Boolean = false, // changes are not confirmed by another device yet
        val memberName: String = "",
        val lastSyncMs: Long = 0L,
        val lastWrittenBytes: Long = 0L,
        val lastAppliedChanges: Int = 0,
        val sessionWrittenBytes: Long = 0L,
        val sessionSyncs: Int = 0,
        val pendingChanges: Long = 0L,
        val folderBytes: Long = 0L,
        val members: List<Member> = emptyList(),
        // ── The other devices ──
        /** What the ways to them are called: "Bluetooth". */
        val btNames: String = "",
        /** The Android permissions that are missing, and the page of Android's settings where devices are paired. */
        val btMissing: List<String> = emptyList(),
        val btSettings: String = "",
        val btAvailable: Boolean = false,
        val btEnabled: Boolean = false,
        val btPermission: Boolean = false,
        /** The chosen devices, address to name. */
        val btPeers: Map<String, String> = emptyMap(),
        val btStatus: String = "",
        val btLastExchangeMs: Long = 0L,
        val btLastSummary: String? = null,
        /** Set when the phones' clocks differ enough to matter for running timers. */
        val btClockWarning: String? = null,
        val btKeepAlive: Boolean = false,
        /** True = Handover, false = Swarm. */
        val ringHandover: Boolean = false,
        /** In Handover: the phone that currently rings. */
        val ringOwnerName: String? = null,
    )

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var pushJob: Job? = null

    /** The merge engine: the big work by message ([data]), the quick looks through its switch ([engine]). */
    private val engine = EngineSwitch(appContext, net, { peerId() }, clock::nowEpochMillis, tasksPaused = { !options.has(SyncOptions.TASKS) }, prepare = { AlarmSwitch.prepare(it) })
    private val data = EngineLine(net)

    /** The shared folder: the work by message ([folder]), the quick looks through its switch ([place]). */
    private val place = FolderSwitch(appContext, net, { folderUri() }, { hasOwnFolder() }, androidUser, { peerId() }, { engine.live() }, clock::nowEpochMillis, { appVersion() }, { memberName() })
    private val folder = FolderLine(net)

    /** When the oldest save that has not been written to the card yet happened; 0 = none waiting. */
    @Volatile private var pendingSince: Long = 0L
    private val options = SyncOptions(appContext)
    /** The links to the chosen devices: orders by message ([links]), the quick looks through the switch ([link]). */
    private val link = LinkSwitch(
        appContext, net, clock, scope, lock, folder, slots.plugs(CONNECTION_SLOT), connections, androidUser, own = { hasOwnFolder() },
        known = object : UserLinks.Memory {
            override var users: Set<Int>
                get() = prefs.getStringSet(KEY_USERS, null).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
                set(v) = prefs.edit().putStringSet(KEY_USERS, v.map { "$it" }.toSet()).apply()
        },
        openExchange = { steady, progress -> place.exchange(memberName(), steady, progress) },
        syncEnabled = { isEnabled() }, onScreen = { onScreen },
        confirm = { place.confirm(it) }, onStatus = { setBtStatus(it) }, onFailure = { news(FAILED, it) },
        onRadio = { scope.launch { refreshDevices() } },
    )
    private val links = LinkLine(net)

    /** Its way out: its reports, and its claim on `foreground-service` for the background link: from the top folder, so straight out through the manifest (7.38.0). */
    private val port = net.port(Node("multi-device-sync", "sync-coordinator.kt"))

    /** One alarm across the synced phones: what happened goes by message ([alarms]), the quick looks through the switch ([alarm]). */
    private val alarm = AlarmSwitch(
        net = net, clock = clock, scope = scope, lock = lock,
        syncEnabled = { isEnabled() },
        database = { engine.db() },
        phoneId = { folder.devices()?.phone },
        phoneName = { Build.MODEL ?: "phone" },
        linkedTo = { link.linkedTo(it) },
        appOnScreen = { onScreen },
        sendSoon = { sendSoon() },
        report = { text -> news(NOTE, text) },
    )
    private val alarms = AlarmLine(net)

    /** Is the app on the screen? As last reported; this object is made before the first page opens, so it hears every change. */
    @Volatile private var onScreen = false
    private var lastScreenReport = 0L

    /** Returns at once. A report that comes after a later one is dropped, so a quick close and open never ends the wrong way round. */
    @Synchronized private fun onScreenChanged(number: Long, on: Boolean) {
        if (number <= lastScreenReport) return
        lastScreenReport = number
        onScreen = on
        if (on) {
            requestSync(quiet = false)
            scope.launch {
                link.look()
                if (onScreen) links.start()
                updateLinkService()
            }
        } else {
            // First of all: this is the only moment another Android user can start reading.
            scope.launch { alarms.noteScheduledRun(); pushNow() }
            // With "keep syncing when closed" the link stays up.
            scope.launch { if (!keepAliveOn() && !onScreen) links.stop() }
        }
    }

    init {
        net.serve(TASK_CHANGED, "sync-coordinator.kt", EndpointHandler<Fields, Unit> { _ ->
            schedulePush()
            if (link.anyone()) quickPush()
            scope.launch { refreshDot() }
            alarms.usedHere()
        })
        net.subscribe(Multicasts.TASK_CHANGED, TASK_CHANGED)
        // A setting changed here and is in its table already (7.81.0). To the sync it is a row like any other.
        net.serve(SETTINGS_CHANGED, "sync-coordinator.kt", EndpointHandler<Fields, Unit> { _ -> sendSoon() })
        net.subscribe(Multicasts.SETTINGS_CHANGED, SETTINGS_CHANGED)
        net.serve(EXCHANGE_CHANGED, "sync-coordinator.kt", EndpointHandler<Fields, Unit> { round -> onRoundDone(round) })
        net.serve(SCREEN_CHANGED, "sync-coordinator.kt", EndpointHandler<Fields, Unit> { f -> onScreenChanged(f.sequence ?: 0L, f.boolean("on")) })
        net.subscribe(Multicasts.SCREEN_CHANGED, SCREEN_CHANGED)
        // The toolbar's sync icon; returns at once.
        net.serve(FULL_SYNC_START, "sync-coordinator.kt", EndpointHandler<Unit, Unit> { _ -> syncNow() })
        // The app shuts down (7.88.0): what is being written is finished, then the lock is kept, so nothing is written or sent until the
        // process ends. Not the caller's to cancel, therefore on this object's own scope.
        net.serve(FULL_SYNC_STOP, "sync-coordinator.kt", EndpointHandler<Unit, Fields> { _ ->
            links.stop()
            scope.launch { lock.lock() }.join()
            Fields.EMPTY
        })
        net.join(APP_STOP, FULL_SYNC_STOP)
        // For a screen that opens after the last report.
        net.serve(STATUS_READ, "sync-coordinator.kt", EndpointHandler<Unit, Fields> { _ -> status().toFields() })
        net.serve(SERVICE_CLAIM, "sync-coordinator.kt", EndpointHandler<Fields, Unit> { f ->
            // Android refused to run the background link (for example the app is not on screen).
            if (f.string("owner") == LINK_OWNER && f.string("state") == "refused") setBtStatus("Background sync could not start — open the app and try again")
        })
        net.subscribe(Multicasts.SERVICE_CLAIM_CHANGED, SERVICE_CLAIM)
        // {path, replace} → {ok, message}, when it is over. On this object's own scope: an asker that goes away does not stop it halfway.
        net.serve(BACKUP_APPLY, "sync-coordinator.kt", EndpointHandler<Fields, Fields> { f ->
            val path = f.string("path")
            val replace = f.boolean("replace")
            scope.async { restore(path, replace) }.await()
        })
        // {} → {copies, path1 …}, newest first
        net.serve(SAFETY_COPIES, "sync-coordinator.kt", EndpointHandler<Unit, Fields> { _ ->
            val paths = engine.safetyCopies().map { it.absolutePath }
            Fields.of("copies" to paths.size, *paths.mapIndexed { i, path -> "path${i + 1}" to path }.toTypedArray())
        })
        scope.launch { startUp() }
    }

    // Settings (called by this capability's own settings screen)

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun folderUri(): Uri? = prefs.getString(KEY_FOLDER, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    /** The sync folder's real path, or null when none is chosen or it is not reachable now. Where the file manager starts. */
    fun folderPath(): String? = place.path()?.absolutePath

    /**
     * Chooses the sync folder from a real path (what the in-app file manager returns). It is stored in the form the
     * rest of this class already reads — a tree URI, `primary:Rel` or `<volume uuid>:Rel` — so reading it back
     * works unchanged and an existing setup keeps working. False when the path is on no known volume.
     */
    fun setFolderPath(dir: File): Boolean {
        val uri = place.toUri(dir) ?: return false
        setFolder(uri)
        return true
    }

    fun hasOwnFolder(): Boolean = prefs.getBoolean(KEY_OWN, false)

    /** Is there a folder to sync with, on the card or inside the app? */
    fun hasFolder(): Boolean = hasOwnFolder() || folderUri() != null

    /** `pm grant` was run for this user, so it can reach the other users of this phone. */
    suspend fun usersAllowed(): Boolean = link.usersAllowed()

    /**
     * Changes between the folder inside the app and the one on the card (7.86.0). The files are brought over first, so nothing starts from
     * zero; those on the card stay. Null when it worked, else the reason, and then nothing has changed. [fresh]: see [FolderLine.move].
     */
    suspend fun useOwnFolder(own: Boolean, fresh: Boolean = false): String? {
        if (own == hasOwnFolder()) return null
        val problem = lock.withLock {
            try {
                engine.start()
                // Without a card so far there is nothing to bring over.
                folder.move(own, fresh || (own && folderUri() == null))
                prefs.edit().putBoolean(KEY_OWN, own).commit()
                null
            } catch (e: Exception) {
                short(e)
            }
        }
        if (problem == null) {
            // Another folder is another device: open links still show the old one.
            links.stop()
            if (onScreen || keepAliveOn()) links.start()
            requestSync(quiet = false)
        }
        refreshUi()
        return problem
    }

    fun setFolder(uri: Uri) {
        prefs.edit().putString(KEY_FOLDER, uri.toString()).apply()
        place.forget()
        refreshUiSoon()
        if (isEnabled()) requestSync(quiet = false)
    }

    /**
     * Switches sync on or off. [joinMode] only matters the first time this
     * user joins a folder that already has shared data.
     *
     * Switching off stops reading and writing the folder; it does not forget
     * anything. Changes made while off are still recorded locally and are
     * sent, correctly dated, when sync is switched on again.
     */
    fun setEnabled(enabled: Boolean, joinMode: JoinMode = JoinMode.KEEP_MINE) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).putString(KEY_JOIN_MODE, joinMode.name).apply()
        if (enabled) {
            requestSync(quiet = false)
            scope.launch { links.start() }   // finds the other users of this phone
        } else {
            scope.launch { publishStatus(SyncPhase.DISABLED, null) }
        }
        refreshUiSoon()
    }

    /** What can be synced, and what this profile syncs of it. */
    val allParts: List<String> get() = SyncOptions.ALL
    fun chosenParts(): Set<String> = options.chosen()

    fun chooseParts(chosen: Set<String>) {
        val before = options.chosen()
        options.choose(chosen)
        scope.launch {
            val tasks = SyncOptions.TASKS in chosen
            val back = if (tasks == SyncOptions.TASKS in before) emptyList() else lock.withLock {
                if (tasks) data.startTasks() else { data.pauseTasks(); emptyList() }
            }
            if (back.isNotEmpty()) port.multicast(Multicasts.MERGED_DATA_CHANGED, SyncRemoteApplied("sync", back.size, back).toFields())
            if (isEnabled()) syncCycle(quiet = true)
        }
    }

    /** Asks for a full sync now (and an exchange with the other phone). Safe from any thread. */
    fun syncNow() {
        requestSync(quiet = false)
        scope.launch { links.exchange(dial = true) }
    }

    /**
     * True when switching sync on would be a first-time join into a folder
     * that already holds other members' data *and* this user has data of its
     * own — the one situation where the user is asked what to do with it.
     */
    suspend fun wouldJoinExistingGroup(): Boolean = lock.withLock {
        try {
            engine.start()
            if (engine.isMember()) return@withLock false
            place.hasOthers(peerId()) && runCatching { engine.hasTasks() }.getOrDefault(false)
        } catch (_: Exception) {
            false
        }
    }

    /** Reloads the member list and folder size for the settings screen (reads a few short lines). */
    fun refreshMembers() {
        scope.launch {
            lock.withLock {
                if (place.problem() != null || runCatching { engine.start() }.isFailure) return@withLock
                val members = runCatching { place.members() }.getOrDefault(emptyList())
                    .map { Member(it.name, it.isMe, it.lastWriteMs, it.bytes) }
                _ui.value = _ui.value.copy(members = members, folderBytes = runCatching { place.bytes() }.getOrDefault(0L))
            }
        }
    }

    // Start-up and triggers

    private suspend fun startUp() {
        migrateLegacySettings()
        try {
            lock.withLock { engine.start() }
        } catch (e: Exception) {
            news(FAILED, "Sync could not start: ${short(e)}")
        }
        alarm.look()
        link.look()
        refreshUi()
        if (isEnabled()) {
            publishStatus(SyncPhase.IDLE, null)
            syncCycle(quiet = false)
        } else {
            publishStatus(SyncPhase.DISABLED, null)
        }
        // Restarted by Android while closed (background sync on): pick the link back up.
        if (keepAliveOn()) links.start()
        pollLoop()
    }

    /**
     * While the app is on screen, look at the folder every few seconds. This
     * is a directory listing — it reads no file contents and writes nothing —
     * and a sync only runs if a file actually grew or appeared, or something
     * local is still waiting to go out.
     */
    private suspend fun pollLoop() {
        while (scope.isActive) {
            delay(POLL_MS)
            if (!isEnabled()) continue
            if (place.path() == null) continue
            // One question a tick, for the links and the dot together: the bus log keeps only the last few hundred lines.
            val seen = onScreen
            val devices = folder.devices(withWaiting = seen)
            if (!seen) {
                if (devices?.keepAlive == true && link.ready(devices)) link.connect(devices)
                continue
            }
            if (devices != null) link.connect(devices)
            val changed = place.changed()
            val pending = runCatching { engine.hasPendingChanges() }.getOrDefault(false)
            if (changed || pending) syncCycle(quiet = true) else refreshDot(devices)
        }
    }

    private fun requestSync(quiet: Boolean) {
        if (!isEnabled()) return
        scope.launch { syncCycle(quiet) }
    }

    /**
     * Writing to the card costs a few file-system blocks however small the
     * change, so writes are batched rather than made per save:
     *
     *  - while the app is in use, wait until the user has been quiet for
     *    [PUSH_QUIET_MS] — saves in the meantime change the same rows again
     *    and again, and a row saved ten times is still ONE journal line;
     *  - but never wait longer than [PUSH_MAX_WAIT_MS] since the first unsent
     *    save;
     *  - what changes while the app is off the screen is written at once;
     *  - and always write the moment the app leaves the screen (see init), which
     *    is the only moment another Android user can start reading.
     *
     * Nothing is at risk while a change waits: it is already recorded in the
     * database in the same transaction as the change itself.
     */
    private fun schedulePush() {
        if (!isEnabled()) return
        val now = clock.nowEpochMillis()
        if (pendingSince == 0L) pendingSince = now
        // Off the screen there is no typing to wait for, and another Android user may read the card any moment (7.81.0).
        val wait = if (!onScreen) BT_EVENT_DEBOUNCE_MS else minOf(PUSH_QUIET_MS, maxOf(0L, PUSH_MAX_WAIT_MS - (now - pendingSince)))
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(wait)
            pushNow()
        }
    }

    // Sync

    /** Writes local changes to the card and nothing else. Cheap; used on every save and on leaving the screen. */
    private suspend fun pushNow() {
        pendingSince = 0L
        if (!isEnabled()) return
        var published: String? = null
        var failure: String? = null
        lock.withLock {
            try {
                engine.start()
                if (!engine.isMember()) return@withLock // joining is done by a full cycle
                val (lines, bytes) = folder.write()
                if (lines > 0) {
                    published = "$lines change(s), $bytes B"
                    noteWritten(bytes)
                }
            } catch (e: Exception) {
                // Not an emergency: the changes stay in the outbox and go out
                // with the next successful write.
                failure = "Changes are waiting — folder not reachable (${short(e)})"
            }
        }
        published?.let { news(WRITTEN, it); links.exchange() }
        failure?.let { publishStatus(SyncPhase.ERROR, it); news(FAILED, it) }
        if (published != null && failure == null) publishStatus(SyncPhase.OK, null)
        refreshUi()
    }

    private suspend fun syncCycle(quiet: Boolean) {
        if (!isEnabled()) return
        if (!quiet) publishStatus(SyncPhase.SYNCING, null)

        var result: Fields? = null
        var failure: String? = null
        val notes = ArrayList<String>()
        var repaired = 0

        lock.withLock {
            try {
                engine.start()
                place.problem()?.let { throw IllegalStateException(it) } // before anything is touched
                if (!engine.hasJoined()) {
                    // First time this user joins a group. Whatever happens
                    // next, the data as it was is kept on internal storage.
                    data.safetyCopy("before-join")?.let { notes.add("Safety copy taken before joining: $it") }
                    data.join()
                }
                val r = folder.round(keepMine = prefs.getString(KEY_JOIN_MODE, null) != JoinMode.GROUP_ONLY.name)
                if (r.long("applied") > 0) {
                    repaired = data.repairRuns()
                    if (repaired > 0) runCatching { folder.write() }
                }
                noteWritten(r.long("bytes"))
                result = r
            } catch (e: Exception) {
                failure = short(e)
            }
        }

        val r = result
        if (r == null) {
            val message = failure ?: "Sync failed"
            publishStatus(SyncPhase.ERROR, message)
            news(FAILED, message)
            refreshUi()
            return
        }

        // ── Tell the rest of the app, in the order things happened ───────────
        val lines = r.long("lines").toInt()
        val applied = r.long("applied").toInt()
        val tables = r.string("tables").split(',').filter { it.isNotEmpty() }
        val writeError = r.stringOr("writeError", "").ifEmpty { null }
        link.livesOn(r.stringOr("device", "").ifEmpty { null }?.let { phoneOf(it) })
        for (n in notes) news(NOTE, n)
        if (lines > 0) {
            news(WRITTEN, "$lines change(s), ${r.long("bytes")} B")
            links.exchange()
        }
        if (r.long("announced") > 0) news(NOTE, "Joined: shared ${r.long("announced")} rows that only this user had")
        if (r.long("discarded") > 0) news(NOTE, "Joined: dropped ${r.long("discarded")} rows the group did not have")
        if (r.boolean("snapshotLoaded")) news(NOTE, "Caught up from a snapshot")
        if (r.boolean("snapshotWritten")) news(NOTE, "Journal folded into a new snapshot")
        if (r.string("drift").isNotEmpty()) news(NOTE, "Self-check: data differed from ${r.string("drift")} at the same point — repairing from snapshots")
        if (r.long("repairLoaded") > 0) news(NOTE, "Repair: merged ${r.long("repairLoaded")} snapshot(s) from other users")
        if (r.long("filesRemoved") > 0) news(NOTE, "Removed ${r.long("filesRemoved")} old journal file(s) everyone has already read")
        if (r.long("damagedLines") > 0) news(NOTE, "Skipped ${r.long("damagedLines")} damaged journal line(s)")
        if (r.long("gaps") > 0) news(NOTE, "Part of another member's journal was missing (${r.long("gaps")})")
        if (r.long("parked") > 0 && options.has(SyncOptions.TASKS)) news(NOTE, "Kept ${r.long("parked")} change(s) this app version cannot use yet")
        if (repaired > 0) news(NOTE, "Two timers were running after merging; paused $repaired")
        if (applied > 0) {
            _ui.value = _ui.value.copy(lastAppliedChanges = applied)
            port.multicast(Multicasts.MERGED_DATA_CHANGED, SyncRemoteApplied("sync", applied, tables).toFields())
            // An alarm stopped elsewhere stops here; with the app closed, alarms follow the other phone.
            alarms.applyShared()
        }
        if (writeError != null) {
            val message = "Changes are waiting — folder not writable ($writeError)"
            publishStatus(SyncPhase.ERROR, message)
            news(FAILED, message)
        } else {
            _ui.value = _ui.value.copy(lastSyncMs = clock.nowEpochMillis(), sessionSyncs = _ui.value.sessionSyncs + 1)
            publishStatus(SyncPhase.OK, null)
        }
        refreshUi()
    }

    // Restore (backup-restore asks; this capability owns the merge engine)

    /** Merges the private, temporary database file at [path] and deletes it. */
    private suspend fun restore(path: String, replace: Boolean): Fields {
        var ok = false
        var message = "Restore did not run"
        var applied: SyncRemoteApplied? = null
        val notes = ArrayList<String>()

        lock.withLock {
            try {
                engine.start()
                data.safetyCopy("before-restore")?.let { notes.add("Safety copy taken before restore: $it") }
                val r = data.restore(path, replace)
                val added = r.long("added").toInt()
                val updated = r.long("updated").toInt()
                val removed = r.long("removed").toInt()
                val tables = r.string("tables").split(',').filter { it.isNotEmpty() }
                if (added + updated + removed > 0) applied = SyncRemoteApplied("restore", added + updated + removed, tables)
                if (r.string("skipped").isNotEmpty()) notes.add("Backup tables this app version does not have were skipped: ${r.string("skipped")}")
                ok = true
                message = "Added $added, updated $updated, removed $removed"
            } catch (e: Exception) {
                // The restore runs in one transaction: a failure here means
                // nothing at all was changed.
                message = "Nothing was changed: ${short(e)}"
            } finally {
                for (suffix in listOf("", "-wal", "-shm", "-journal")) File(path + suffix).delete()
            }
        }

        for (n in notes) news(NOTE, n)
        applied?.let { port.multicast(Multicasts.MERGED_DATA_CHANGED, it.toFields()) }
        // If this user is in a sync group the restored rows are now ordinary
        // local changes; send them on their way.
        if (ok && isEnabled()) scope.launch { syncCycle(quiet = true) }
        return Fields.of("ok" to ok, "message" to message)
    }

    // The other devices
    //
    // A link copies the sync folder's files between the two phones
    // (DeviceExchange); the normal sync then reads them. It runs only while the
    // app is on screen on BOTH phones: Android gives the radio and the card to
    // the foreground user. The choice of phone is stored in the sync folder
    // (device.json), so it is made once per phone, not once per Android user;
    // the "Nearby devices" permission, however, is granted per Android user.

    /** The devices that can be chosen, as (name, address), for the settings screen. */
    suspend fun pairedPhones(): List<Pair<String, String>> = link.pairedDevices()

    fun devicePermissionGranted() {
        scope.launch {
            link.look()
            refreshUi()
            if (onScreen) links.start()
        }
    }

    /**
     * Switches device-to-device sync on or off for this phone (all its Android users). [chosen] (address to name) replaces the chosen
     * devices; null leaves them as they are.
     */
    fun setDevices(enabled: Boolean, chosen: Map<String, String>? = null) {
        chooseJob?.cancel()
        chooseJob = scope.launch {
            if (chosen != null) delay(CHOOSE_QUIET_MS)   // several ticks in a row are one choice; the last one counts
            if (place.path() == null) {
                _ui.value = _ui.value.copy(btStatus = "Choose the sync folder first")
                return@launch
            }
            try {
                folder.setDevices(enabled, chosen)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(btStatus = "Could not save: ${short(e)}")
                return@launch
            }
            btLive = ""
            links.stop()
            if (enabled) links.start()
            updateLinkService()
            refreshUi()
        }
    }

    private var chooseJob: Job? = null

    /** Swarm (every phone rings) or Handover (only the phone used last). One setting for all phones. */
    fun setRingMode(handover: Boolean) {
        scope.launch {
            alarms.setHandover(handover)
            refreshUi()
        }
    }

    /** "Keep syncing when the app is closed" — this phone, all its Android users. */
    fun setKeepAlive(on: Boolean) {
        scope.launch {
            if (place.path() == null) return@launch
            try { folder.setKeepAlive(on) } catch (_: Exception) { }
            updateLinkService()
            refreshUi()
        }
    }

    private suspend fun keepAliveOn(): Boolean {
        val s = folder.devices()
        return s?.keepAlive == true && link.ready(s)
    }

    /**
     * Asks the foreground-service capability to start or stop the background link to match the
     * setting. Starting only works while on screen; if Android refuses, `service-claim.changed`
     * comes back (handled in init). This capability no longer owns a service or a notification.
     */
    private fun updateLinkService() {
        scope.launch {
            val devices = folder.devices()
            if (devices?.keepAlive == true && link.ready(devices)) {
                val peer = devices.peers.takeIf { it.isNotEmpty() }?.joinToString { it.name } ?: lastPeerName ?: "the other phone"
                lastPeerName = peer
                port.call<Fields, ForegroundClaimResult>(CLAIM_START,
                    ForegroundServiceRequest(
                        ownerId = LINK_OWNER, type = ForegroundServiceType.CONNECTED_DEVICE,
                        content = NotificationContent(
                            id = LINK_NOTIFICATION_ID,
                            channelId = LINK_CHANNEL_ID,
                            channelName = "Sync with another phone",
                            importance = NotificationImportance.LOW,
                            title = "Syncing with $peer",
                            text = "Keeps timers and alarms in step while the app is closed",
                            icon = NotificationIconKind.SYNC,
                            ongoing = true,
                            opensApp = true,
                        ),
                    ).toFields(),
                )
            } else {
                port.call<String, Unit>(CLAIM_STOP, LINK_OWNER)
            }
        }
    }

    @Volatile private var lastPeerName: String? = null

    /** The report of `link/` after a round with another device. */
    private fun onRoundDone(r: Fields) {
        val filesSent = r.long("filesSent").toInt()
        val filesReceived = r.long("filesReceived").toInt()
        val bytesSent = r.long("bytesSent")
        val bytesReceived = r.long("bytesReceived")
        val filesDeleted = r.long("filesDeleted").toInt()
        val clockOffsetMs = r.long("clockOffsetMs")
        val name = r.string("name")
        val confirmed = r.boolean("confirmed")
        val samePhone = r.boolean("samePhone")
        val moved = bytesSent > 0 || bytesReceived > 0 || filesDeleted > 0
        if (samePhone) {
            _ui.value = _ui.value.copy(users = link.usersSeen())
            if (moved) news(EXCHANGED, "with $name (this phone): sent $filesSent file(s) / $bytesSent B, received $filesReceived / $bytesReceived B")
            // On a shared card the files may have come with another user's exchange already.
            if (filesReceived > 0 || place.changed()) requestSync(quiet = true)
            return
        }
        val clockWarning = if (kotlin.math.abs(clockOffsetMs) > BT_CLOCK_WARN_MS) {
            "The phones' clocks differ by ${kotlin.math.abs(clockOffsetMs) / 1000} s. Timers started on one phone will " +
                "look that much off on the other. Turn on automatic date & time on both."
        } else null
        val previousWarning = _ui.value.btClockWarning
        _ui.value = _ui.value.copy(
            btLastExchangeMs = if (moved) clock.nowEpochMillis() else _ui.value.btLastExchangeMs,
            btLastSummary = if (moved) {
                "sent ${filesSent} file(s) / ${kb(bytesSent)}, received ${filesReceived} / ${kb(bytesReceived)}"
            } else _ui.value.btLastSummary,
            btClockWarning = clockWarning,
        )
        scope.launch {
            if (moved) {
                news(EXCHANGED, "with $name: sent $filesSent file(s) / $bytesSent B, received $filesReceived / $bytesReceived B, " +
                    "deleted $filesDeleted, its clock is $clockOffsetMs ms ahead")
            }
            if (clockWarning != null && previousWarning == null) news(NOTE, clockWarning)
            if (confirmed) refreshDot()
            if (filesReceived > 0) syncCycle(quiet = true)
        }
    }

    /** Something that others should have soon: at once over a live link, else with the next write to the card. */
    private fun sendSoon() { if (link.anyone()) quickPush() else schedulePush() }

    private var quickPushJob: Job? = null

    /**
     * With a live link a save goes out almost at once: saves within
     * [BT_EVENT_DEBOUNCE_MS] of each other (one tap often saves several rows)
     * are written to the folder together, and the others are told.
     * Without a link the slower card batching ([schedulePush]) applies.
     */
    private fun quickPush() {
        quickPushJob?.cancel()
        quickPushJob = scope.launch {
            delay(BT_EVENT_DEBOUNCE_MS)
            pushNow()
        }
    }

    /** What the link itself last reported; shown when nothing more basic is missing. */
    @Volatile private var btLive: String = ""

    private fun setBtStatus(text: String) {
        btLive = text
        if (_ui.value.btStatus != text) _ui.value = _ui.value.copy(btStatus = text)
    }

    private fun kb(bytes: Long): String = if (bytes < 1024) "$bytes B" else "${bytes / 1024} KB"

    // Plumbing

    /**
     * This member's identity. Kept in its own preferences file — not the
     * database, and not `eevdf_prefs` — so neither a restore of the data nor
     * a restore of the settings can ever hand one user another user's id.
     */
    private fun peerId(): String {
        prefs.getString(KEY_PEER, null)?.let { return it }
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        val random = java.security.SecureRandom()
        val id = buildString { repeat(10) { append(alphabet[random.nextInt(alphabet.length)]) } }
        prefs.edit().putString(KEY_PEER, id).apply()
        return id
    }

    private val androidUser: Int get() = android.os.Process.myUid() / 100_000

    /** "Pixel 7 · user 10" — how this member appears to the others. */
    private fun memberName(): String {
        return "${Build.MODEL} · user $androidUser"
    }

    private fun appVersion(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "?"
    } catch (_: Exception) {
        "?"
    }

    private fun noteWritten(bytes: Long) {
        if (bytes <= 0L) return
        _ui.value = _ui.value.copy(
            lastWrittenBytes = bytes,
            sessionWrittenBytes = _ui.value.sessionWrittenBytes + bytes,
        )
    }

    private suspend fun refreshUi() { refreshOwn(); refreshDevices() }

    /** For a caller that cannot wait: this profile's part at once, the devices, which are read from the folder, a moment later. */
    private fun refreshUiSoon() { refreshOwn(); scope.launch { refreshDevices() } }

    private fun refreshOwn() {
        _ui.value = _ui.value.copy(
            enabled = isEnabled(),
            joined = runCatching { engine.isMember() }.getOrDefault(false),
            folderLabel = place.label(),
            ownFolder = hasOwnFolder(),
            users = link.usersSeen(),
            memberName = memberName(),
            pendingChanges = runCatching { engine.outboxSize() }.getOrDefault(0L),
        )
    }

    private suspend fun refreshDevices() {
        val bt = folder.devices()
        val ways = link.ways
        val inTheWay = ways.problem(bt?.peers.orEmpty())
        _ui.value = _ui.value.copy(
            btKeepAlive = bt?.keepAlive == true,
            ringHandover = alarm.isHandover,
            ringOwnerName = alarm.ownerName,
            btNames = ways.names,
            btMissing = ways.missing,
            btSettings = ways.settings,
            btAvailable = ways.isAvailable,
            btEnabled = bt?.withDevices == true,
            btPermission = ways.hasPermission(),
            btPeers = bt?.peers.orEmpty().associate { it.address to it.name },
            btStatus = when {
                !ways.isAvailable -> "This phone has no ${ways.names}"
                bt?.withDevices != true -> "Off"
                inTheWay != null -> inTheWay
                bt.peers.isEmpty() -> "Choose the other devices"
                else -> btLive.ifEmpty { "Waiting for ${bt.peers.joinToString { it.name }}" }
            },
        )
    }

    private fun status() = _ui.value.let { SyncStatus(it.phase, it.message, it.waiting) }

    /** [devices]: a fresh answer with `waiting`, when the caller has one. */
    private suspend fun publishStatus(phase: SyncPhase, message: String?, devices: SyncDevices? = null) {
        val waiting = phase == SyncPhase.OK && (devices ?: folder.devices(withWaiting = true))?.waiting == true
        val current = _ui.value
        if (current.phase == phase && current.message == message && current.waiting == waiting) return
        _ui.value = current.copy(phase = phase, message = message, waiting = waiting)
        port.multicast(Multicasts.SYNC_STATUS_CHANGED, status().toFields())
    }

    /** Green or orange: only while all is well; a problem stays red. */
    private suspend fun refreshDot(devices: SyncDevices? = null) { if (_ui.value.phase == SyncPhase.OK) publishStatus(SyncPhase.OK, null, devices) }

    /** A line in the bus log: what was written, what arrived, what went wrong, not just that "a sync ran". */
    private fun news(what: String, text: String) { port.multicast(Multicasts.SYNC_NEWS_CHANGED, Fields.of("what" to what, "text" to text)) }

    private fun short(e: Throwable): String = (e.message ?: e.javaClass.simpleName).take(120)

    /**
     * Carries the folder chosen in the old sync over to the new one, once.
     * Sync is deliberately NOT switched on automatically: with the old
     * design every user held a full copy, and which user joins first matters
     * (see the settings screen's first-run note), so that stays a decision.
     */
    private fun migrateLegacySettings() {
        if (prefs.getBoolean(KEY_LEGACY_DONE, false)) return
        val legacy = appContext.getSharedPreferences("eevdf_prefs", Context.MODE_PRIVATE)
        val edit = prefs.edit().putBoolean(KEY_LEGACY_DONE, true)
        legacy.getString("multiuser_sync_uri", null)?.let { if (prefs.getString(KEY_FOLDER, null) == null) edit.putString(KEY_FOLDER, it) }
        edit.apply()
        legacy.edit()
            .remove("multiuser_sync_enabled").remove("multiuser_sync_last_version")
            .apply()
    }

    companion object {
        const val CAPABILITY_ID = "multi-device-sync"
        /** Where a way to other devices plugs in. */
        private const val CONNECTION_SLOT = "sync.connection"
        private val SCREEN_CHANGED = Address("multi-device-sync", "screen.changed")
        private val SERVICE_CLAIM = Address("multi-device-sync", "service-claim.changed")
        /** Everyone who has to finish something before the app ends is in this group (7.90.0). */
        private val APP_STOP = Address("group", "app", "app.stop")
        private val FULL_SYNC_STOP = Address("multi-device-sync", "full-sync.stop")
        private val FULL_SYNC_START = Address("multi-device-sync", "full-sync.start")
        private val BACKUP_APPLY = Address("multi-device-sync", "backup.apply")
        private val SAFETY_COPIES = Address("multi-device-sync", "safety-copies.read")
        private val STATUS_READ = Address("multi-device-sync", "status.read")
        private const val WRITTEN = "written"
        private const val EXCHANGED = "exchanged"
        private const val FAILED = "failed"
        private const val NOTE = "note"
        private val TASK_CHANGED = Address("multi-device-sync", "task.changed")
        private val SETTINGS_CHANGED = Address("multi-device-sync", "settings.changed")
        private val EXCHANGE_CHANGED = Address("multi-device-sync", "exchange.changed")

        // The background link's claim on the foreground service. Ids kept from the old
        // SyncLinkService so the user's notification-channel settings carry over.
        private const val LINK_OWNER = "sync-link"
        private val CLAIM_START = Address("foreground-service", "claim.start")
        private val CLAIM_STOP = Address("foreground-service", "claim.stop")
        private const val LINK_NOTIFICATION_ID = 7421
        private const val LINK_CHANNEL_ID = "eevdf_sync_link"

        private const val PREFS = "eevdf_sync"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_FOLDER = "folder_uri"
        private const val KEY_OWN = "own_folder"
        private const val KEY_USERS = "met_users"
        private const val KEY_PEER = "peer_id"
        private const val KEY_JOIN_MODE = "join_mode"
        private const val KEY_LEGACY_DONE = "legacy_migrated"

        private const val POLL_MS = 10_000L
        private const val CHOOSE_QUIET_MS = 700L
        /** Saves this close together go across as one round. */
        private const val BT_EVENT_DEBOUNCE_MS = 400L
        /** Above this, running timers would visibly disagree between the phones. */
        private const val BT_CLOCK_WARN_MS = 2_000L

        private const val PUSH_QUIET_MS = 5L * 60L * 1000L
        private const val PUSH_MAX_WAIT_MS = 15L * 60L * 1000L
    }
}
