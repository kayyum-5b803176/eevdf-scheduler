package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.eventbus.ForegroundClaimResult
import android.content.Context
import android.net.Uri
import android.os.Build
import com.eevdf.capabilities.taskstorage.TaskDatabase
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.BackupRestoreRequest
import com.eevdf.kernel.eventbus.BackupRestoreResult
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import com.eevdf.kernel.eventbus.RestoreMode
import com.eevdf.kernel.eventbus.SyncDeviceExchanged
import com.eevdf.kernel.eventbus.SyncLocalPublished
import com.eevdf.kernel.eventbus.SyncPhase
import com.eevdf.kernel.eventbus.SyncRemoteApplied
import com.eevdf.kernel.eventbus.SyncStatus
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.toFields
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Decides WHEN to sync and reports what happened. The merging itself is
 * [SyncEngine]; the card and one full pass are behind `folder/` ([FolderLine] asks, 7.79.3).
 *
 * ── Everything arrives and leaves on the bus (rule 3) ────────────────────────
 *
 *   IN   task.changed             → write my changes out (debounced)
 *        app.foreground-changed   → true: full sync now ("app open — data synced")
 *                                   false: write my changes out NOW, before the
 *                                   user switches Android user and this process
 *                                   may be frozen or killed
 *        sync.now-requested       → full sync now (toolbar icon, settings button)
 *        backup.restore-requested → restore through the merge engine
 *        backup.safety-copies-requested (request) → list of safety copies
 *
 *   OUT  sync.status-changed (retained)   sync.local-published
 *        sync.remote-applied              sync.failed
 *        sync.maintenance                 backup.restore-finished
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
    private val bus: EventBus,
    private val net: CoreRouter,
    private val clock: Clock,
) {
    /** What a user wants done, at join time, with rows only this user has. */
    enum class JoinMode { KEEP_MINE, GROUP_ONLY }

    data class Member(val name: String, val isMe: Boolean, val lastWriteMs: Long, val bytes: Long)

    /** Everything the settings screen shows. Collected as a flow; never polled. */
    data class UiState(
        val enabled: Boolean = false,
        val joined: Boolean = false,
        val folderLabel: String? = null,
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
        // ── The other phone (Bluetooth) ──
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

    @Volatile private var engine: SyncEngine? = null
    private var pushJob: Job? = null

    /** The shared folder: the work by message ([folder]), the quick looks through its switch ([place]). */
    private val place = FolderSwitch(appContext, net, { folderUri() }, { peerId() }, { engine }, clock::nowEpochMillis, { appVersion() }, { memberName() })
    private val folder = FolderLine(net)

    private val link = BluetoothLink(appContext)

    /** When the oldest save that has not been written to the card yet happened; 0 = none waiting. */
    @Volatile private var pendingSince: Long = 0L
    private val clocks = ClockReport(appContext, net)
    private val options = SyncOptions(appContext)
    private val settingsSync = SettingsSync(
        appContext, net, options, scope, lock, database = { engine(); db() }, place = { peerId() }, enabled = { isEnabled() },
        now = clock::nowEpochMillis, sendSoon = { if (links.anyOpen()) quickPush() else schedulePush() },
    )

    /** The live Bluetooth links to the chosen devices. */
    private val links: PhoneLinks by lazy {
        PhoneLinks(
            link = link, clock = clock, scope = scope, lock = lock,
            folder = folder,
            openExchange = { progress -> place.exchange(memberName(), clocks::steady, progress) },
            ready = { bluetoothReady(it) },
            mayDial = { bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true || it.keepAlive },
            onRound = { onRoundDone(it) }, onStatus = { setBtStatus(it) },
            onFailure = { report(Topics.SYNC_FAILED, it) },
        )
    }
    /** Its claim on `foreground-service` for the Bluetooth link: from this file in `logic/`, so out through `logic/logic-switch.kt` first (7.38.0). */
    private val claimPort = net.port(Node("multi-device-sync", LogicSwitch.FOLDER, "sync-coordinator.kt"))

    /** One alarm across the synced phones: shared stop, ring modes, alarms kept in step while closed. */
    private val alarms: AlarmSync by lazy {
        AlarmSync(
            bus = bus,
            net = net,
            clock = clock,
            scope = scope,
            lock = lock,
            syncEnabled = { isEnabled() },
            database = { db() },
            phoneId = { folder.devices()?.id },
            phoneName = { Build.MODEL ?: "phone" },
            linkedTo = { links.linkedTo(it) },
            appOnScreen = { bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true },
            sendSoon = { if (links.anyOpen()) quickPush() else schedulePush() },
            report = { text -> report(Topics.SYNC_MAINTENANCE, text) },
        )
    }

    init {
        alarms.start()
        net.serve(TASK_CHANGED, "sync-coordinator.kt", EndpointHandler<Fields, Unit> { _ ->
            schedulePush()
            if (links.anyOpen()) quickPush()
            scope.launch { refreshDot() }
            alarms.onLocalAction()
        })
        net.subscribe(Multicasts.TASK_CHANGED, TASK_CHANGED)
        bus.subscribe(Topics.APP_FOREGROUND_CHANGED, CAPABILITY_ID) { foreground ->
            if (foreground) {
                requestSync(quiet = false)
                links.start()
                updateLinkService()
            } else {
                alarms.onBackground()
                scope.launch { pushNow() }
                // With "keep syncing when closed" the link stays up.
                if (!keepAliveOn()) links.stop()
            }
        }
        bus.subscribe(Topics.SYNC_NOW_REQUESTED, CAPABILITY_ID) { syncNow() }
        bus.subscribe(Topics.FOREGROUND_SERVICE_REFUSED, CAPABILITY_ID) { owner ->
            // Android refused to run the background link (for example the app is not on screen).
            if (owner == LINK_OWNER) setBtStatus("Background sync could not start — open the app and try again")
        }
        bus.subscribe(Topics.BACKUP_RESTORE_REQUESTED, CAPABILITY_ID) { request ->
            scope.launch { restore(request) }
        }
        bus.respondTo(Topics.SAFETY_COPIES_REQUESTED, CAPABILITY_ID) { safetyCopies().map { it.absolutePath } }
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
            settingsSync.check()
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
                val e = engine()
                if (tasks) e.resumeTasks() else { e.tasksPaused = true; emptyList() }
            }
            if (back.isNotEmpty()) bus.publish(Topics.SYNC_REMOTE_APPLIED, SyncRemoteApplied("sync", back.size, back), CAPABILITY_ID)
            settingsSync.check()
            if (isEnabled()) syncCycle(quiet = true)
        }
    }

    /** Asks for a full sync now (and an exchange with the other phone). Safe from any thread. */
    fun syncNow() {
        requestSync(quiet = false)
        links.syncNow()
    }

    /**
     * True when switching sync on would be a first-time join into a folder
     * that already holds other members' data *and* this user has data of its
     * own — the one situation where the user is asked what to do with it.
     */
    suspend fun wouldJoinExistingGroup(): Boolean = lock.withLock {
        try {
            val e = engine()
            if (e.isBootstrapped && e.isAnnounced) return@withLock false
            place.hasOthers(peerId()) && hasLocalTasks()
        } catch (_: Exception) {
            false
        }
    }

    /** Reloads the member list and folder size for the settings screen (reads a few short lines). */
    fun refreshMembers() {
        scope.launch {
            lock.withLock {
                if (place.problem() != null || runCatching { engine() }.isFailure) return@withLock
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
            lock.withLock { engine() }
        } catch (e: Exception) {
            report(Topics.SYNC_FAILED, "Sync could not start: ${short(e)}")
        }
        alarms.refresh()
        refreshUi()
        if (isEnabled()) {
            publishStatus(SyncPhase.IDLE, null)
            syncCycle(quiet = false)
            settingsSync.check()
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
            val onScreen = bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true
            val devices = folder.devices(withWaiting = onScreen)
            if (!onScreen) {
                if (devices?.keepAlive == true && bluetoothReady(devices)) links.connect(devices)
                continue
            }
            if (devices != null) links.connect(devices)
            val changed = place.changed()
            val pending = runCatching { engine?.hasPendingLocalChanges() == true }.getOrDefault(false)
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
        val wait = minOf(PUSH_QUIET_MS, maxOf(0L, PUSH_MAX_WAIT_MS - (now - pendingSince)))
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
        var published: SyncLocalPublished? = null
        var failure: String? = null
        lock.withLock {
            try {
                val e = engine()
                if (!e.isBootstrapped || !e.isAnnounced) return@withLock // joining is done by a full cycle
                val (lines, bytes) = folder.write()
                if (lines > 0) {
                    published = SyncLocalPublished(lines, bytes)
                    noteWritten(bytes)
                }
            } catch (e: Exception) {
                // Not an emergency: the changes stay in the outbox and go out
                // with the next successful write.
                failure = "Changes are waiting — folder not reachable (${short(e)})"
            }
        }
        published?.let { bus.publish(Topics.SYNC_LOCAL_PUBLISHED, it, CAPABILITY_ID) }
        failure?.let { publishStatus(SyncPhase.ERROR, it); report(Topics.SYNC_FAILED, it) }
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
                val e = engine()
                place.problem()?.let { throw IllegalStateException(it) } // before anything is touched
                if (!e.isBootstrapped) {
                    // First time this user joins a group. Whatever happens
                    // next, the data as it was is kept on internal storage.
                    safetyCopy("before-join")?.let { notes.add("Safety copy taken before joining: ${it.name}") }
                    e.bootstrap()
                }
                val r = folder.round(keepMine = prefs.getString(KEY_JOIN_MODE, null) != JoinMode.GROUP_ONLY.name)
                if (r.long("applied") > 0) {
                    repaired = TaskRunInvariants.enforceSingleRunningTask(db())
                    // Both phones may have credited the same expired run.
                    repaired += TaskRunInvariants.dedupeRecentRuns(db(), clock.nowEpochMillis() - DEDUPE_WINDOW_MS)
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
            report(Topics.SYNC_FAILED, message)
            refreshUi()
            return
        }

        // ── Tell the rest of the app, in the order things happened ───────────
        val lines = r.long("lines").toInt()
        val applied = r.long("applied").toInt()
        val tables = r.string("tables").split(',').filter { it.isNotEmpty() }
        val writeError = r.stringOr("writeError", "").ifEmpty { null }
        clocks.livesOn(r.stringOr("device", "").ifEmpty { null })
        for (n in notes) report(Topics.SYNC_MAINTENANCE, n)
        if (lines > 0) {
            bus.publish(Topics.SYNC_LOCAL_PUBLISHED, SyncLocalPublished(lines, r.long("bytes")), CAPABILITY_ID)
            links.requestRound()
        }
        if (r.long("announced") > 0) report(Topics.SYNC_MAINTENANCE, "Joined: shared ${r.long("announced")} rows that only this user had")
        if (r.long("discarded") > 0) report(Topics.SYNC_MAINTENANCE, "Joined: dropped ${r.long("discarded")} rows the group did not have")
        if (r.boolean("snapshotLoaded")) report(Topics.SYNC_MAINTENANCE, "Caught up from a snapshot")
        if (r.boolean("snapshotWritten")) report(Topics.SYNC_MAINTENANCE, "Journal folded into a new snapshot")
        if (r.string("drift").isNotEmpty()) report(Topics.SYNC_MAINTENANCE, "Self-check: data differed from ${r.string("drift")} at the same point — repairing from snapshots")
        if (r.long("repairLoaded") > 0) report(Topics.SYNC_MAINTENANCE, "Repair: merged ${r.long("repairLoaded")} snapshot(s) from other users")
        if (r.long("filesRemoved") > 0) report(Topics.SYNC_MAINTENANCE, "Removed ${r.long("filesRemoved")} old journal file(s) everyone has already read")
        if (r.long("damagedLines") > 0) report(Topics.SYNC_MAINTENANCE, "Skipped ${r.long("damagedLines")} damaged journal line(s)")
        if (r.long("gaps") > 0) report(Topics.SYNC_MAINTENANCE, "Part of another member's journal was missing (${r.long("gaps")})")
        if (r.long("parked") > 0 && options.has(SyncOptions.TASKS)) report(Topics.SYNC_MAINTENANCE, "Kept ${r.long("parked")} change(s) this app version cannot use yet")
        if (repaired > 0) report(Topics.SYNC_MAINTENANCE, "Two timers were running after merging; paused $repaired")
        if (applied > 0) {
            _ui.value = _ui.value.copy(lastAppliedChanges = applied)
            bus.publish(
                Topics.SYNC_REMOTE_APPLIED,
                SyncRemoteApplied("sync", applied, tables),
                CAPABILITY_ID,
            )
            if ("shared_setting" in tables) settingsSync.check()
            // An alarm stopped elsewhere stops here; with the app closed, alarms follow the other phone.
            alarms.afterMerge()
        }
        if (writeError != null) {
            val message = "Changes are waiting — folder not writable ($writeError)"
            publishStatus(SyncPhase.ERROR, message)
            report(Topics.SYNC_FAILED, message)
        } else {
            _ui.value = _ui.value.copy(lastSyncMs = clock.nowEpochMillis(), sessionSyncs = _ui.value.sessionSyncs + 1)
            publishStatus(SyncPhase.OK, null)
        }
        refreshUi()
    }

    // Restore (backup-restore asks; this capability owns the merge engine)

    private suspend fun restore(request: BackupRestoreRequest) {
        var outcome = BackupRestoreResult(false, "Restore did not run")
        var applied: SyncRemoteApplied? = null
        val notes = ArrayList<String>()

        lock.withLock {
            outcome = try {
                val e = engine()
                safetyCopy("before-restore")?.let { notes.add("Safety copy taken before restore: ${it.name}") }
                FileSyncDb(request.databasePath).use { source ->
                    require(SyncSchema.describe(source, "tasks") != null) {
                        "This file does not contain Scheduler data"
                    }
                    val mode = if (request.mode == RestoreMode.REPLACE) SyncEngine.RestoreMode.REPLACE
                    else SyncEngine.RestoreMode.MERGE
                    val r = DeviceTables.restoreAll(e, db(), source, mode, clock.nowEpochMillis())
                    val changes = r.added + r.updated + r.removed
                    if (changes > 0) applied = SyncRemoteApplied("restore", changes, r.tablesRestored.toList())
                    if (r.tablesSkipped.isNotEmpty()) {
                        notes.add("Backup tables this app version does not have were skipped: ${r.tablesSkipped.joinToString()}")
                    }
                    BackupRestoreResult(
                        ok = true,
                        message = "Added ${r.added}, updated ${r.updated}, removed ${r.removed}",
                        added = r.added, updated = r.updated, removed = r.removed,
                    )
                }
            } catch (e: Exception) {
                // The restore runs in one transaction: a failure here means
                // nothing at all was changed.
                BackupRestoreResult(false, "Nothing was changed: ${short(e)}")
            } finally {
                for (suffix in listOf("", "-wal", "-shm", "-journal")) File(request.databasePath + suffix).delete()
            }
        }

        for (n in notes) report(Topics.SYNC_MAINTENANCE, n)
        applied?.let { bus.publish(Topics.SYNC_REMOTE_APPLIED, it, CAPABILITY_ID) }
        bus.publish(Topics.BACKUP_RESTORE_FINISHED, outcome, CAPABILITY_ID)
        // If this user is in a sync group the restored rows are now ordinary
        // local changes; send them on their way.
        if (outcome.ok && isEnabled()) syncCycle(quiet = true)
    }

    // ── Safety copies ─────────────────────────────────────────────────────────

    private fun safetyDir() = File(appContext.filesDir, "safety-copies")

    private fun safetyCopies(): List<File> =
        safetyDir().listFiles { f -> f.name.endsWith(".db") }?.sortedByDescending { it.name } ?: emptyList()

    /** Returns the copy, or null if it could not be made (never a reason to block the user). */
    private fun safetyCopy(reason: String): File? = try {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(clock.nowEpochMillis()))
        val target = File(safetyDir(), "$stamp-$reason.db")
        db().copyTo(target)
        safetyCopies().drop(KEEP_SAFETY_COPIES).forEach { it.delete() }
        target
    } catch (_: Exception) {
        null
    }

    // The other devices (Bluetooth)
    //
    // Bluetooth copies the sync folder's files between the two phones
    // (DeviceExchange); the normal sync then reads them. It runs only while the
    // app is on screen on BOTH phones: Android gives Bluetooth and the card to
    // the foreground user. The choice of phone is stored in the sync folder
    // (device.json), so it is made once per phone, not once per Android user;
    // the "Nearby devices" permission, however, is granted per Android user.

    /** Paired devices as (name, address), for the settings screen. */
    fun pairedPhones(): List<Pair<String, String>> = link.pairedDevices()

    fun bluetoothPermissionGranted() {
        refreshUiSoon()
        if (bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true) links.start()
    }

    /**
     * Switches device-to-device sync on or off for this phone (all its Android users). [chosen] (address to name) replaces the chosen
     * devices; null leaves them as they are.
     */
    fun setBluetooth(enabled: Boolean, chosen: Map<String, String>? = null) {
        chooseJob?.cancel()
        chooseJob = scope.launch {
            if (chosen != null) delay(CHOOSE_QUIET_MS)   // several ticks in a row are one choice; the last one counts
            if (place.path() == null) {
                _ui.value = _ui.value.copy(btStatus = "Choose the sync folder first")
                return@launch
            }
            try {
                folder.setBluetooth(enabled, chosen)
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
            alarms.setRingMode(if (handover) RingMode.HANDOVER else RingMode.SWARM)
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
        return s?.keepAlive == true && bluetoothReady(s)
    }

    /**
     * Asks the foreground-service capability to start or stop the background link to match the
     * setting. Starting only works while on screen; if Android refuses, FOREGROUND_SERVICE_REFUSED
     * comes back (handled in init). This capability no longer owns a service or a notification.
     */
    private fun updateLinkService() {
        scope.launch {
            val devices = folder.devices()
            if (devices?.keepAlive == true && bluetoothReady(devices)) {
                val peer = devices.peers.takeIf { it.isNotEmpty() }?.joinToString { it.name } ?: lastPeerName ?: "the other phone"
                lastPeerName = peer
                claimPort.call<Fields, ForegroundClaimResult>(CLAIM_START,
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
                claimPort.call<String, Unit>(CLAIM_STOP, LINK_OWNER)
            }
        }
    }

    @Volatile private var lastPeerName: String? = null

    private fun bluetoothReady(s: SyncDevices?): Boolean =
        isEnabled() && s != null && s.bluetooth && s.peers.isNotEmpty() &&
            link.isAvailable && link.hasPermission() && link.isOn()

    private fun onRoundDone(r: DeviceExchange.Result) {
        val moved = r.bytesSent > 0 || r.bytesReceived > 0 || r.filesDeleted > 0
        val clockWarning = if (kotlin.math.abs(r.clockOffsetMs) > BT_CLOCK_WARN_MS) {
            "The phones' clocks differ by ${kotlin.math.abs(r.clockOffsetMs) / 1000} s. Timers started on one phone will " +
                "look that much off on the other. Turn on automatic date & time on both."
        } else null
        val previousWarning = _ui.value.btClockWarning
        _ui.value = _ui.value.copy(
            btLastExchangeMs = if (moved) clock.nowEpochMillis() else _ui.value.btLastExchangeMs,
            btLastSummary = if (moved) {
                "sent ${r.filesSent} file(s) / ${kb(r.bytesSent)}, received ${r.filesReceived} / ${kb(r.bytesReceived)}"
            } else _ui.value.btLastSummary,
            btClockWarning = clockWarning,
        )
        scope.launch {
            if (moved) {
                bus.publish(
                    Topics.SYNC_DEVICE_EXCHANGED,
                    SyncDeviceExchanged(r.remoteName, r.filesSent, r.filesReceived, r.bytesSent, r.bytesReceived, r.filesDeleted, r.clockOffsetMs),
                    CAPABILITY_ID,
                )
            }
            if (clockWarning != null && previousWarning == null) report(Topics.SYNC_MAINTENANCE, clockWarning)
            clocks.met(r) { folder.devices()?.id }
            if (r.confirmed != null) { place.confirm(r); refreshDot() }
            if (r.filesReceived > 0) syncCycle(quiet = true)
        }
    }

    private var quickPushJob: Job? = null

    /**
     * With a live link a save goes out almost at once: saves within
     * [BT_EVENT_DEBOUNCE_MS] of each other (one tap often saves several rows)
     * are written to the folder together, then the other phone is told.
     * Without a link the slower card batching ([schedulePush]) applies.
     */
    private fun quickPush() {
        quickPushJob?.cancel()
        quickPushJob = scope.launch {
            delay(BT_EVENT_DEBOUNCE_MS)
            pushNow()
            links.requestRound()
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

    private fun db(): RoomSyncDb = RoomSyncDb(TaskDatabase.getDatabase(appContext))

    /** Call only while holding [lock]. */
    private fun engine(): SyncEngine = engine ?: run {
        // Created before the engine looks at the schema, so they are synced like any table.
        SharedState(db()).ensure()
        SyncEngine(db(), peerId(), clock::nowEpochMillis).also {
            it.tasksPaused = !options.has(SyncOptions.TASKS)
            it.init()
            engine = it
        }
    }

    private fun hasLocalTasks(): Boolean =
        runCatching { (db().queryLong("SELECT EXISTS(SELECT 1 FROM tasks)") ?: 0L) != 0L }.getOrDefault(false)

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

    /** "Pixel 7 · user 10" — how this member appears to the others. */
    private fun memberName(): String {
        val androidUser = android.os.Process.myUid() / 100_000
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
        val e = engine
        _ui.value = _ui.value.copy(
            enabled = isEnabled(),
            joined = runCatching { e?.isBootstrapped == true && e.isAnnounced }.getOrDefault(false),
            folderLabel = place.label(),
            memberName = memberName(),
            pendingChanges = runCatching { e?.outboxSize() ?: 0L }.getOrDefault(0L),
        )
    }

    private suspend fun refreshDevices() {
        val bt = folder.devices()
        _ui.value = _ui.value.copy(
            btKeepAlive = bt?.keepAlive == true,
            ringHandover = alarms.mode == RingMode.HANDOVER,
            ringOwnerName = alarms.ownerName,
            btAvailable = link.isAvailable,
            btEnabled = bt?.bluetooth == true,
            btPermission = link.hasPermission(),
            btPeers = bt?.peers.orEmpty().associate { it.address to it.name },
            btStatus = when {
                !link.isAvailable -> "This phone has no Bluetooth"
                bt?.bluetooth != true -> "Off"
                !link.hasPermission() -> "Allow \"Nearby devices\" for this app (needed once in every Android user)"
                !link.isOn() -> "Bluetooth is switched off"
                bt.peers.isEmpty() -> "Choose the other devices"
                else -> btLive.ifEmpty { "Waiting for ${bt.peers.joinToString { it.name }}" }
            },
        )
    }

    /** [devices]: a fresh answer with `waiting`, when the caller has one. */
    private suspend fun publishStatus(phase: SyncPhase, message: String?, devices: SyncDevices? = null) {
        val waiting = phase == SyncPhase.OK && (devices ?: folder.devices(withWaiting = true))?.waiting == true
        val current = _ui.value
        if (current.phase == phase && current.message == message && current.waiting == waiting) return
        _ui.value = current.copy(phase = phase, message = message, waiting = waiting)
        bus.publish(Topics.SYNC_STATUS_CHANGED, SyncStatus(phase, message, waiting), CAPABILITY_ID)
    }

    /** Green or orange: only while all is well; a problem stays red. */
    private suspend fun refreshDot(devices: SyncDevices? = null) { if (_ui.value.phase == SyncPhase.OK) publishStatus(SyncPhase.OK, null, devices) }

    private suspend fun report(topic: com.eevdf.kernel.eventbus.Topic<String>, text: String) {
        bus.publish(topic, text, CAPABILITY_ID)
    }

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
        private val TASK_CHANGED = Address("multi-device-sync", "logic", "task.changed")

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
        private const val KEY_PEER = "peer_id"
        private const val KEY_JOIN_MODE = "join_mode"
        private const val KEY_LEGACY_DONE = "legacy_migrated"

        private const val POLL_MS = 10_000L
        private const val CHOOSE_QUIET_MS = 700L
        /** Saves this close together go across as one round. */
        private const val BT_EVENT_DEBOUNCE_MS = 400L
        /** Above this, running timers would visibly disagree between the phones. */
        private const val BT_CLOCK_WARN_MS = 2_000L

        /** How far back to look for a run credited on both phones. */
        private const val DEDUPE_WINDOW_MS = 48L * 60L * 60L * 1000L

        private const val PUSH_QUIET_MS = 5L * 60L * 1000L
        private const val PUSH_MAX_WAIT_MS = 15L * 60L * 1000L
        private const val KEEP_SAFETY_COPIES = 5
    }
}
