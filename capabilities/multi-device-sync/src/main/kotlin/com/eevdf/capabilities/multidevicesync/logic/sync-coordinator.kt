package com.eevdf.capabilities.multidevicesync.logic

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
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
import com.eevdf.kernel.eventbus.UserLinkStatus
import com.eevdf.kernel.eventbus.RestoreMode
import com.eevdf.kernel.eventbus.SyncDeviceExchanged
import com.eevdf.kernel.eventbus.SyncLocalPublished
import com.eevdf.kernel.eventbus.SyncPhase
import com.eevdf.kernel.eventbus.SyncRemoteApplied
import com.eevdf.kernel.eventbus.SyncStatus
import com.eevdf.kernel.eventbus.Topics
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Decides WHEN to sync and reports what happened. The merging itself is
 * [SyncEngine]; the card is [SyncFolder]; one full pass is [SyncSession].
 *
 * ── Everything arrives and leaves on the bus (rule 3) ────────────────────────
 *
 *   IN   task.saved               → write my changes out (debounced)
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
        val btPeerName: String? = null,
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
    private var session: SyncSession? = null
    private var sessionDir: File? = null
    private var pushJob: Job? = null
    private var lastFingerprint: String = ""

    private val link = BluetoothLink(appContext)
    private var listenJob: Job? = null
    @Volatile private var serverSocket: android.bluetooth.BluetoothServerSocket? = null
    @Volatile private var lastAttemptMs = 0L
    @Volatile private var retryMs = BT_RETRY_MIN_MS

    /** When the oldest save that has not been written to the card yet happened; 0 = none waiting. */
    @Volatile private var pendingSince: Long = 0L

    /** One alarm across the synced phones: shared stop, ring modes, alarms kept in step while closed. */
    private val alarms: AlarmSync by lazy {
        AlarmSync(
            bus = bus,
            clock = clock,
            scope = scope,
            lock = lock,
            syncEnabled = { isEnabled() },
            database = { db() },
            phoneId = { runCatching { phoneFolder()?.deviceId() }.getOrNull() },
            phoneName = { Build.MODEL ?: "phone" },
            linkedPhone = { btSession?.takeIf { it.isOpen }?.peer?.deviceId },
            appOnScreen = { bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true },
            sendSoon = { if (linkOpen()) quickPush() else schedulePush() },
            report = { text -> report(Topics.SYNC_MAINTENANCE, text) },
        )
    }

    /**
     * Cross-user cards (the `user-link` capability), as the Tool tab shows them. Reached only over the bus: the status
     * topic is retained, so a screen opened later starts with the right answer.
     */
    private val _userLink = MutableStateFlow(bus.getLast(Topics.USER_LINK_STATUS_CHANGED) ?: UserLinkStatus())
    val userLink: StateFlow<UserLinkStatus> = _userLink.asStateFlow()

    /** Switches cross-user cards on or off for THIS Android user. */
    fun setUserLink(on: Boolean) {
        scope.launch { bus.publish(Topics.USER_LINK_ENABLE_REQUESTED, on, CAPABILITY_ID) }
    }

    /**
     * Multiuser ping (Tool tab): send a small row to the other users, log what they sent. The log is a private file in
     * this user's own storage and is never synced; the ping row itself travels like any other change.
     */
    val ping: PingTool by lazy {
        PingTool(
            clock = clock,
            scope = scope,
            lock = lock,
            syncEnabled = { isEnabled() },
            database = { db() },
            memberId = { peerId() },
            memberName = { memberName() },
            phoneId = { runCatching { phoneFolder()?.deviceId() }.getOrNull() },
            push = { pushForPing() },
            appOnScreen = { bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true },
            store = FilePingLogStore(File(appContext.filesDir, PING_LOG_FILE)),
            keepAlive = { on -> updatePingService(on) },
            failureReason = { lastPushFailure },
            global = GlobalPingChannel(AndroidGlobalPingStore(appContext), android.os.Process.myUid() / 100_000),
            listenKeepAlive = { on -> updatePingListenService(on) },
        )
    }

    init {
        alarms.start()
        bus.subscribe(Topics.TASK_SAVED, CAPABILITY_ID) {
            schedulePush()
            if (linkOpen()) quickPush()
            alarms.onLocalAction()
        }
        bus.subscribe(Topics.APP_FOREGROUND_CHANGED, CAPABILITY_ID) { foreground ->
            if (foreground) {
                requestSync(quiet = false)
                startBluetooth()
                updateLinkService()
            } else {
                alarms.onBackground()
                scope.launch { pushNow() }
                // With "keep syncing when closed" the link stays up.
                if (!keepAliveOn()) stopBluetooth()
            }
        }
        bus.subscribe(Topics.SYNC_NOW_REQUESTED, CAPABILITY_ID) { syncNow() }
        bus.subscribe(Topics.USER_LINK_STATUS_CHANGED, CAPABILITY_ID) { status -> _userLink.value = status }
        bus.subscribe(Topics.FOREGROUND_SERVICE_REFUSED, CAPABILITY_ID) { owner ->
            // Android refused to run the background link (for example the app is not on screen).
            if (owner == LINK_OWNER) setBtStatus("Background sync could not start — open the app and try again")
            if (owner == PING_LISTEN_OWNER) ping.listenRefused()
            if (owner == PING_OWNER) scope.launch { report(Topics.SYNC_MAINTENANCE, "Ping could not keep running in the background — Android refused the service") }
        }
        bus.subscribe(Topics.BACKUP_RESTORE_REQUESTED, CAPABILITY_ID) { request ->
            scope.launch { restore(request) }
        }
        bus.respondTo(Topics.SAFETY_COPIES_REQUESTED, CAPABILITY_ID) { safetyCopies().map { it.absolutePath } }
        scope.launch { startUp() }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Settings (called by this capability's own settings screen)
    // ═════════════════════════════════════════════════════════════════════════

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun folderUri(): Uri? = prefs.getString(KEY_FOLDER, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    fun setFolder(uri: Uri) {
        prefs.edit().putString(KEY_FOLDER, uri.toString()).apply()
        session = null
        lastFingerprint = ""
        refreshUi()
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
        } else {
            scope.launch { publishStatus(SyncPhase.DISABLED, null) }
        }
        refreshUi()
    }

    /** Asks for a full sync now (and an exchange with the other phone). Safe from any thread. */
    fun syncNow() {
        requestSync(quiet = false)
        syncPhoneNow()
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
            val dir = resolveFolder() ?: return@withLock false
            val folder = SyncFolder(dir, peerId())
            val othersPresent = folder.segments().keys.any { it != peerId() } || folder.snapshots().isNotEmpty()
            othersPresent && hasLocalTasks()
        } catch (_: Exception) {
            false
        }
    }

    /** Reloads the member list and folder size for the settings screen (reads a few short lines). */
    fun refreshMembers() {
        scope.launch {
            lock.withLock {
                val s = runCatching { currentSession() }.getOrNull() ?: return@withLock
                val members = runCatching { s.members() }.getOrDefault(emptyList())
                    .map { Member(it.name, it.isMe, it.lastWriteMs, it.bytes) }
                _ui.value = _ui.value.copy(members = members, folderBytes = runCatching { s.folderBytes() }.getOrDefault(0L))
            }
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Start-up and triggers
    // ═════════════════════════════════════════════════════════════════════════

    private suspend fun startUp() {
        migrateLegacySettings()
        try {
            lock.withLock { engine() }
        } catch (e: Exception) {
            report(Topics.SYNC_FAILED, "Sync could not start: ${short(e)}")
        }
        alarms.refresh()
        ping.refresh()
        refreshUi()
        if (isEnabled()) {
            publishStatus(SyncPhase.IDLE, null)
            syncCycle(quiet = false)
        } else {
            publishStatus(SyncPhase.DISABLED, null)
        }
        // Restarted by Android while closed (background sync on): pick the link back up.
        if (keepAliveOn()) startBluetooth()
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
            pollDelay()
            if (!isEnabled()) continue
            if (bus.getLast(Topics.APP_FOREGROUND_CHANGED) != true) {
                if (keepAliveOn()) maybeConnectToPhone()
                continue
            }
            val dir = resolveFolder() ?: continue
            maybeConnectToPhone()
            val changed = fingerprint(dir) != lastFingerprint
            val pending = runCatching { engine?.hasPendingLocalChanges() == true }.getOrDefault(false)
            if (changed || pending) syncCycle(quiet = true)
        }
    }

    /**
     * Set by the Tool tab while it is on screen: look at the folder every [FAST_POLL_MS] instead of every [POLL_MS],
     * so a ping from another user shows up within a couple of seconds. Off again when the tab is left.
     */
    @Volatile private var fastPoll = false

    fun setFastPoll(on: Boolean) {
        fastPoll = on
    }

    /** [POLL_MS] in small steps, so a switch to fast polling takes effect within half a second. */
    private suspend fun pollDelay() {
        var waited = 0L
        while (waited < POLL_MS) {
            delay(POLL_TICK_MS)
            waited += POLL_TICK_MS
            if (fastPoll && waited >= FAST_POLL_MS) return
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

    // ═════════════════════════════════════════════════════════════════════════
    // Sync
    // ═════════════════════════════════════════════════════════════════════════

    /** The folder's error text from the last failed push; the ping shows it so a failure can be diagnosed. */
    @Volatile private var lastPushFailure: String? = null

    /** Writes local changes to the card and nothing else. Cheap; used on every save and on leaving the screen. */
    private suspend fun pushNow(): Boolean {
        pendingSince = 0L
        if (!isEnabled()) return false
        var published: SyncLocalPublished? = null
        var failure: String? = null
        lock.withLock {
            try {
                val e = engine()
                if (!e.isBootstrapped || !e.isAnnounced) return@withLock // joining is done by a full cycle
                val (lines, bytes) = currentSession().pushOnly()
                if (lines > 0) {
                    published = SyncLocalPublished(lines, bytes)
                    noteWritten(bytes)
                }
            } catch (e: Exception) {
                // Not an emergency: the changes stay in the outbox and go out
                // with the next successful write.
                failure = "Changes are waiting — folder not reachable (${short(e)})"
                lastPushFailure = "${e.javaClass.simpleName}: ${short(e)}"
            }
        }
        published?.let { bus.publish(Topics.SYNC_LOCAL_PUBLISHED, it, CAPABILITY_ID) }
        failure?.let { publishStatus(SyncPhase.ERROR, it); report(Topics.SYNC_FAILED, it) }
        if (published != null && failure == null) publishStatus(SyncPhase.OK, null)
        refreshUi()
        return failure == null
    }

    /** The ping's push: written to the folder now, and a live Bluetooth link is asked for a round. False if the write failed. */
    private suspend fun pushForPing(): Boolean {
        // Not joined yet: the row would never leave this user, so do not pretend it was sent.
        val e = engine
        if (e == null || !e.isBootstrapped || !e.isAnnounced) {
            lastPushFailure = "this user has not joined the sync group yet"
            return false
        }
        lastPushFailure = null
        val ok = pushNow()
        if (ok) btSession?.requestRound()
        return ok
    }

    private suspend fun syncCycle(quiet: Boolean) {
        if (!isEnabled()) return
        if (!quiet) publishStatus(SyncPhase.SYNCING, null)

        var result: SyncSession.CycleResult? = null
        var failure: String? = null
        val notes = ArrayList<String>()
        var repaired = 0

        lock.withLock {
            try {
                val e = engine()
                val s = currentSession() // throws, before anything is touched, if the folder is unusable
                if (!e.isBootstrapped) {
                    // First time this user joins a group. Whatever happens
                    // next, the data as it was is kept on internal storage.
                    safetyCopy("before-join")?.let { notes.add("Safety copy taken before joining: ${it.name}") }
                    e.bootstrap()
                }
                val r = s.cycle(joinChoice())
                if (r.applied.applied > 0) {
                    repaired = TaskRunInvariants.enforceSingleRunningTask(db())
                    // Both phones may have credited the same expired run.
                    repaired += TaskRunInvariants.dedupeRecentRuns(db(), clock.nowEpochMillis() - DEDUPE_WINDOW_MS)
                    if (repaired > 0) runCatching { s.pushOnly() }
                }
                sessionDir?.let { lastFingerprint = fingerprint(it) }
                noteWritten(r.bytesWritten)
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
        for (n in notes) report(Topics.SYNC_MAINTENANCE, n)
        if (r.linesWritten > 0) {
            bus.publish(Topics.SYNC_LOCAL_PUBLISHED, SyncLocalPublished(r.linesWritten, r.bytesWritten), CAPABILITY_ID)
            btSession?.requestRound()
        }
        if (r.announced > 0) report(Topics.SYNC_MAINTENANCE, "Joined: shared ${r.announced} rows that only this user had")
        if (r.discarded > 0) report(Topics.SYNC_MAINTENANCE, "Joined: dropped ${r.discarded} rows the group did not have")
        if (r.snapshotLoaded) report(Topics.SYNC_MAINTENANCE, "Caught up from a snapshot")
        if (r.snapshotWritten) report(Topics.SYNC_MAINTENANCE, "Journal folded into a new snapshot")
        if (r.drift.isNotEmpty()) report(Topics.SYNC_MAINTENANCE, "Self-check: data differed from ${r.drift.joinToString()} at the same point — repairing from snapshots")
        if (r.repairLoaded > 0) report(Topics.SYNC_MAINTENANCE, "Repair: merged ${r.repairLoaded} snapshot(s) from other users")
        if (r.journalFilesRemoved > 0) report(Topics.SYNC_MAINTENANCE, "Removed ${r.journalFilesRemoved} old journal file(s) everyone has already read")
        if (r.damagedLines > 0) report(Topics.SYNC_MAINTENANCE, "Skipped ${r.damagedLines} damaged journal line(s)")
        if (r.gaps > 0) report(Topics.SYNC_MAINTENANCE, "Part of another member's journal was missing (${r.gaps})")
        if (r.applied.parked > 0) report(Topics.SYNC_MAINTENANCE, "Kept ${r.applied.parked} change(s) this app version cannot use yet")
        if (repaired > 0) report(Topics.SYNC_MAINTENANCE, "Two timers were running after merging; paused $repaired")
        if (r.applied.applied > 0) {
            _ui.value = _ui.value.copy(lastAppliedChanges = r.applied.applied)
            bus.publish(
                Topics.SYNC_REMOTE_APPLIED,
                SyncRemoteApplied("sync", r.applied.applied, r.applied.tables.toList()),
                CAPABILITY_ID,
            )
            // An alarm stopped elsewhere stops here; with the app closed, alarms follow the other phone.
            alarms.afterMerge()
            // A ping from another user arrived: log it.
            if (PingState.TABLE in r.applied.tables) ping.afterMerge()
        }
        val writeError = r.writeError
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

    // ═════════════════════════════════════════════════════════════════════════
    // Restore (backup-restore asks; this capability owns the merge engine)
    // ═════════════════════════════════════════════════════════════════════════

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
                    val r = e.restoreFrom(source, mode, TaskRunInvariants::neutraliseRestoredRow)
                    TaskRunInvariants.enforceSingleRunningTask(db())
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

    // ═════════════════════════════════════════════════════════════════════════
    // The other phone (Bluetooth)
    // ═════════════════════════════════════════════════════════════════════════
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
        refreshUi()
        if (bus.getLast(Topics.APP_FOREGROUND_CHANGED) == true) startBluetooth()
    }

    /** Switches phone-to-phone sync on or off for this phone (all its Android users). */
    fun setBluetooth(enabled: Boolean, address: String? = null, name: String? = null) {
        scope.launch {
            val folder = phoneFolder()
            if (folder == null) {
                _ui.value = _ui.value.copy(btStatus = "Choose the sync folder first")
                return@launch
            }
            try {
                val s = folder.deviceSettings()
                val peerChanged = address != null && address != s.peerAddress
                folder.saveDeviceSettings(
                    s.copy(
                        bluetoothEnabled = enabled,
                        peerAddress = address ?: s.peerAddress,
                        peerName = name ?: s.peerName,
                        peerDeviceId = if (peerChanged) null else s.peerDeviceId,
                    )
                )
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(btStatus = "Could not save: ${short(e)}")
                return@launch
            }
            retryMs = BT_RETRY_MIN_MS
            lastAttemptMs = 0L
            btLive = ""
            stopBluetooth()
            if (enabled) startBluetooth()
            updateLinkService()
            refreshUi()
        }
    }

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
            val folder = phoneFolder() ?: return@launch
            try { folder.saveDeviceSettings(folder.deviceSettings().copy(keepAlive = on)) } catch (_: Exception) { }
            updateLinkService()
            refreshUi()
        }
    }

    private fun keepAliveOn(): Boolean {
        val s = bluetoothSettings()
        return s?.keepAlive == true && bluetoothReady(s)
    }

    /**
     * Asks the foreground-service capability to start or stop the background link to match the
     * setting. Starting only works while on screen; if Android refuses, FOREGROUND_SERVICE_REFUSED
     * comes back (handled in init). This capability no longer owns a service or a notification.
     */
    /**
     * A ping run holds a claim on the shared foreground service while it lasts, so the process keeps running when
     * the user switches to another Android user. Started only from the Tool tab (the app is on screen then), so
     * Android's background-start rules do not apply.
     */
    private fun updatePingService(on: Boolean) = claimPingService(
        PING_OWNER, PING_NOTIFICATION_ID, "Multiuser ping is running", "Sending a small message to the other users", on,
    )

    /** The same service, held while "listen in background" is on. */
    private fun updatePingListenService(on: Boolean) = claimPingService(
        PING_LISTEN_OWNER, PING_LISTEN_NOTIFICATION_ID, "Multiuser ping is listening",
        "Watching for pings from the other users", on,
    )

    private fun claimPingService(owner: String, notificationId: Int, title: String, text: String, on: Boolean) {
        scope.launch {
            if (on) {
                bus.publish(
                    Topics.FOREGROUND_SERVICE_START_REQUESTED,
                    ForegroundServiceRequest(
                        ownerId = owner,
                        type = ForegroundServiceType.DATA_SYNC,
                        content = NotificationContent(
                            id = notificationId,
                            channelId = PING_CHANNEL_ID,
                            channelName = "Multiuser ping",
                            importance = NotificationImportance.LOW,
                            title = title,
                            text = text,
                            icon = NotificationIconKind.SYNC,
                            ongoing = true,
                            opensApp = true,
                        ),
                    ),
                    CAPABILITY_ID,
                )
            } else {
                bus.publish(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, owner, CAPABILITY_ID)
            }
        }
    }

    private fun updateLinkService() {
        scope.launch {
            if (keepAliveOn()) {
                val peer = bluetoothSettings()?.peerName ?: lastPeerName ?: "the other phone"
                lastPeerName = peer
                bus.publish(
                    Topics.FOREGROUND_SERVICE_START_REQUESTED,
                    ForegroundServiceRequest(
                        ownerId = LINK_OWNER,
                        type = ForegroundServiceType.CONNECTED_DEVICE,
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
                    ),
                    CAPABILITY_ID,
                )
            } else {
                bus.publish(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, LINK_OWNER, CAPABILITY_ID)
            }
        }
    }

    @Volatile private var lastPeerName: String? = null

    /** "Sync now" also tries the other phone straight away. */
    private fun syncPhoneNow() {
        val session = btSession
        if (session != null && session.isOpen) { session.requestRound(); return }
        lastAttemptMs = 0L
        retryMs = BT_RETRY_MIN_MS
        scope.launch { maybeConnectToPhone(force = true) }
    }

    private fun phoneFolder(): SyncFolder? = resolveFolder()?.let { SyncFolder(it, peerId()) }

    private fun bluetoothSettings(): SyncFolder.DeviceSettings? =
        try { phoneFolder()?.deviceSettings() } catch (_: Exception) { null }

    private fun bluetoothReady(s: SyncFolder.DeviceSettings?): Boolean =
        isEnabled() && s != null && s.bluetoothEnabled && s.peerAddress != null &&
            link.isAvailable && link.hasPermission() && link.isOn()

    // ── The live link ─────────────────────────────────────────────────────────
    //
    // One connection stays open while the app is on screen on both phones
    // (DeviceSession). A change here is written to the folder ~0.4 s after the
    // save and the other phone is told at once, so it shows there within a
    // second or two.
    //
    // Battery: between changes the link is silent except for a one-byte
    // keep-alive every [BT_KEEPALIVE_MS]; nothing runs while the app is in the
    // background; and since a phone dials the moment its app opens, the other
    // phone only needs to retry rarely ([BT_RETRY_MIN_MS] doubling to
    // [BT_RETRY_MAX_MS]) — each attempt is what wakes the radio.

    @Volatile private var btSession: DeviceSession? = null
    /** The phone that dialled the current link; decides which link wins if both phones dialled at once. */
    @Volatile private var btSessionDialer: String? = null
    private val dialing = java.util.concurrent.atomic.AtomicBoolean(false)
    private var quickPushJob: Job? = null

    private fun linkOpen(): Boolean = btSession?.isOpen == true

    /** Listens for the other phone while the app is on screen, and dials it once straight away. */
    private fun startBluetooth() {
        if (listenJob?.isActive == true) return
        val s = bluetoothSettings()
        if (!bluetoothReady(s)) { refreshUi(); return }
        listenJob = scope.launch {
            try {
                val server = link.listen()
                serverSocket = server
                if (!linkOpen()) setBtStatus("Waiting for ${s?.peerName ?: "the other phone"}")
                while (isActive) {
                    val socket = server.accept() // blocks; ends when stopBluetooth closes the server
                    val trusted = bluetoothSettings()?.peerAddress
                    if (trusted == null || !link.remoteAddress(socket).equals(trusted, ignoreCase = true)) {
                        // Only the phone chosen on this side may connect.
                        try { socket.close() } catch (_: java.io.IOException) { }
                        continue
                    }
                    runSession(socket, initiator = false)
                }
            } catch (_: java.io.IOException) {
                // closed by stopBluetooth, or Bluetooth switched off
            } finally {
                serverSocket = null
            }
        }
        // Opening the app is the moment the other phone is most likely waiting.
        lastAttemptMs = 0L
        retryMs = BT_RETRY_MIN_MS
        scope.launch {
            delay((0L..BT_DIAL_JITTER_MS).random())
            maybeConnectToPhone(force = true)
        }
    }

    private fun stopBluetooth() {
        try { serverSocket?.close() } catch (_: java.io.IOException) { }
        serverSocket = null
        listenJob?.cancel()
        listenJob = null
        btSession?.close()
    }

    /** Dials the other phone when there is no live link and it is time to try again. */
    private suspend fun maybeConnectToPhone(force: Boolean = false) {
        if (linkOpen()) return
        val s = bluetoothSettings()
        if (!bluetoothReady(s) || s == null) return
        if (bus.getLast(Topics.APP_FOREGROUND_CHANGED) != true && !keepAliveOn()) return
        val now = clock.nowEpochMillis()
        if (!force && now - lastAttemptMs < retryMs) return
        if (!dialing.compareAndSet(false, true)) return
        lastAttemptMs = now
        try {
            val socket = try {
                link.connect(s.peerAddress!!)
            } catch (_: java.io.IOException) {
                // Out of range, Bluetooth off there, or the app not open there.
                // Routine: back off quietly instead of filling the event log.
                retryMs = minOf(retryMs * 2, BT_RETRY_MAX_MS)
                if (!linkOpen()) setBtStatus("Not reachable — is the app open on ${s.peerName ?: "the other phone"}?")
                return
            }
            if (linkOpen()) { try { socket.close() } catch (_: java.io.IOException) { }; return }
            runSession(socket, initiator = true)
        } finally {
            dialing.set(false)
        }
    }

    /** Starts a live session on [socket]; returns at once (the session runs on its own thread). */
    private fun runSession(socket: android.bluetooth.BluetoothSocket, initiator: Boolean) {
        scope.launch {
            val folder = phoneFolder()
            if (folder == null) { try { socket.close() } catch (_: java.io.IOException) { }; return@launch }
            val myId = folder.deviceId()
            val lastProgress = java.util.concurrent.atomic.AtomicLong(clock.nowEpochMillis())
            val inRound = java.util.concurrent.atomic.AtomicBoolean(false)
            val exchange = DeviceExchange(folder, memberName(), clock::nowEpochMillis) { lastProgress.set(clock.nowEpochMillis()) }
            val holder = arrayOfNulls<DeviceSession>(1)
            val session = DeviceSession(
                exchange = exchange,
                initiator = initiator,
                input = socket.inputStream,
                output = socket.outputStream,
                closeLink = { try { socket.close() } catch (_: java.io.IOException) { } },
                onConnected = { peer -> registerSession(holder[0]!!, if (initiator) myId else peer.deviceId, peer, folder) },
                aroundRound = { body ->
                    // A round never overlaps a local sync, restore or snapshot.
                    runBlocking {
                        lock.withLock {
                            lastProgress.set(clock.nowEpochMillis()); inRound.set(true)
                            try { body() } finally { inRound.set(false) }
                        }
                    }
                },
                onRound = { r -> onRoundDone(r) },
                keepAliveMs = BT_KEEPALIVE_MS,
            )
            holder[0] = session
            // A round whose bytes stop moving is cut off; it resumes on the next link.
            val watchdog = launch {
                while (isActive) {
                    delay(2_000L)
                    if (inRound.get() && clock.nowEpochMillis() - lastProgress.get() > BT_STALL_MS) { session.close(); break }
                }
            }
            var failure: String? = null
            try {
                session.run()
            } catch (e: DeviceExchange.ProtocolException) {
                failure = "The other phone: ${short(e)}"
            } catch (_: Exception) {
                // the link ended: other app closed, out of range, Bluetooth off
            } finally {
                watchdog.cancel()
                val wasCurrent = synchronized(this@SyncCoordinator) {
                    (btSession === session).also { if (it) { btSession = null; btSessionDialer = null } }
                }
                if (wasCurrent) {
                    retryMs = BT_RETRY_MIN_MS
                    lastAttemptMs = clock.nowEpochMillis()
                    setBtStatus(failure ?: "Disconnected — reconnects when the app is open on both phones")
                }
            }
            failure?.let { report(Topics.SYNC_FAILED, it) }
        }
    }

    /**
     * Called right after the handshake. If both phones dialled at the same
     * moment there are two links; both phones keep the one dialled by the
     * phone with the smaller id, so they always agree on which one survives.
     */
    private fun registerSession(
        session: DeviceSession,
        dialer: String,
        peer: DeviceExchange.Peer,
        folder: SyncFolder,
    ): Boolean {
        synchronized(this) {
            val current = btSession
            if (current != null && current !== session && current.isOpen) {
                val currentDialer = btSessionDialer ?: ""
                if (currentDialer < dialer) return false // keep the existing link
                current.close()
            }
            btSession = session
            btSessionDialer = dialer
        }
        try {
            val s = folder.deviceSettings()
            if (s.peerDeviceId != peer.deviceId) folder.saveDeviceSettings(s.copy(peerDeviceId = peer.deviceId))
        } catch (_: Exception) { }
        retryMs = BT_RETRY_MIN_MS
        setBtStatus("Connected to ${peer.name} — changes go across within a second or two")
        return true
    }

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
            // What arrived is merged now; this is what makes it appear on screen.
            if (r.filesReceived > 0) syncCycle(quiet = true)
        }
    }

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
            btSession?.requestRound()
        }
    }

    /** What the link itself last reported; shown when nothing more basic is missing. */
    @Volatile private var btLive: String = ""

    private fun setBtStatus(text: String) {
        btLive = text
        if (_ui.value.btStatus != text) _ui.value = _ui.value.copy(btStatus = text)
    }

    private fun kb(bytes: Long): String = if (bytes < 1024) "$bytes B" else "${bytes / 1024} KB"

    // ═════════════════════════════════════════════════════════════════════════
    // Plumbing
    // ═════════════════════════════════════════════════════════════════════════

    private fun db(): RoomSyncDb = RoomSyncDb(TaskDatabase.getDatabase(appContext))

    /** Call only while holding [lock]. */
    private fun engine(): SyncEngine = engine ?: run {
        // Created before the engine looks at the schema, so they are synced like any table.
        SharedState(db()).ensure()
        SyncEngine(db(), peerId(), clock::nowEpochMillis).also {
            it.init()
            engine = it
        }
    }

    /** Call only while holding [lock]. Throws if no usable folder is set. */
    private fun currentSession(): SyncSession {
        val dir = resolveFolder() ?: throw IllegalStateException(folderProblem())
        val existing = session
        if (existing != null && sessionDir == dir) return existing
        return SyncSession(engine(), SyncFolder(dir, peerId()), clock::nowEpochMillis, appVersion(), memberName()).also {
            session = it
            sessionDir = dir
        }
    }

    private fun joinChoice(): SyncSession.JoinChoice =
        if (prefs.getString(KEY_JOIN_MODE, null) == JoinMode.GROUP_ONLY.name) SyncSession.JoinChoice.GROUP_ONLY
        else SyncSession.JoinChoice.KEEP_MINE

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

    private fun refreshUi() {
        val e = engine
        _ui.value = _ui.value.copy(
            enabled = isEnabled(),
            joined = runCatching { e?.isBootstrapped == true && e.isAnnounced }.getOrDefault(false),
            folderLabel = folderUri()?.let { displayPath(it) },
            memberName = memberName(),
            pendingChanges = runCatching { e?.outboxSize() ?: 0L }.getOrDefault(0L),
        )
        val bt = bluetoothSettings()
        _ui.value = _ui.value.copy(
            btKeepAlive = bt?.keepAlive == true,
            ringHandover = alarms.mode == RingMode.HANDOVER,
            ringOwnerName = alarms.ownerName,
            btAvailable = link.isAvailable,
            btEnabled = bt?.bluetoothEnabled == true,
            btPermission = link.hasPermission(),
            btPeerName = bt?.peerName,
            btStatus = when {
                !link.isAvailable -> "This phone has no Bluetooth"
                bt?.bluetoothEnabled != true -> "Off"
                !link.hasPermission() -> "Allow \"Nearby devices\" for this app (needed once in every Android user)"
                !link.isOn() -> "Bluetooth is switched off"
                bt.peerAddress == null -> "Choose the other phone"
                else -> btLive.ifEmpty { "Waiting for ${bt.peerName ?: "the other phone"}" }
            },
        )
    }

    private suspend fun publishStatus(phase: SyncPhase, message: String?) {
        val current = _ui.value
        if (current.phase == phase && current.message == message) return
        _ui.value = current.copy(phase = phase, message = message)
        bus.publish(Topics.SYNC_STATUS_CHANGED, SyncStatus(phase, message), CAPABILITY_ID)
    }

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

    // ── Folder access ─────────────────────────────────────────────────────────

    /**
     * A cheap "did anything change" check: the names and sizes of the files
     * other members write. No file is opened.
     */
    private fun fingerprint(dir: File): String {
        val me = "j-${peerId()}-"
        val sb = StringBuilder()
        for (sub in listOf("journal", "snap")) {
            val files = File(File(dir, SyncFolder.DIR), sub).listFiles() ?: continue
            for (f in files.sortedBy { it.name }) {
                if (f.name.startsWith(me)) continue
                sb.append(f.name).append(':').append(f.length()).append(';')
            }
        }
        return sb.toString()
    }

    private fun folderProblem(): String = when {
        folderUri() == null -> "No sync folder chosen"
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager() ->
            "Allow 'All files access' for this app so it can use the sync folder"
        else -> "Sync folder is not reachable (is the SD card inserted?)"
    }

    private fun resolveFolder(): File? {
        val uri = folderUri() ?: return null
        val file = treeUriToFile(uri) ?: return null
        return if (file.isDirectory) file else null
    }

    /**
     * Turns the folder-picker's tree URI into a real path, so files are read
     * and appended with plain java.io — an append through the Storage Access
     * Framework cannot be flushed to the card reliably.
     *
     *   primary:Download/Sync   → /storage/emulated/<user>/Download/Sync
     *   ABCD-1234:Sync          → /storage/ABCD-1234/Sync      (SD card / USB)
     */
    private fun treeUriToFile(treeUri: Uri): File? = try {
        val rawPath = treeUri.path
        if (rawPath == null || !rawPath.startsWith("/tree/")) {
            null
        } else {
            val docId = rawPath.removePrefix("/tree/").substringBefore("/document/")
            val colon = docId.indexOf(':')
            if (colon < 0) {
                null
            } else {
                val volume = docId.substring(0, colon)
                val relative = docId.substring(colon + 1)
                val root: File? = if (volume.equals("primary", ignoreCase = true)) {
                    Environment.getExternalStorageDirectory()
                } else {
                    val sm = appContext.getSystemService(Context.STORAGE_SERVICE) as StorageManager
                    sm.storageVolumes.firstOrNull { it.uuid?.equals(volume, ignoreCase = true) == true }?.directory
                        ?: File("/storage/$volume").takeIf { it.isDirectory }
                }
                root?.let { if (relative.isEmpty()) it else File(it, relative) }
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun displayPath(uri: Uri): String {
        val docId = (uri.path ?: return uri.toString()).removePrefix("/tree/").substringBefore("/document/")
        val colon = docId.indexOf(':')
        if (colon < 0) return docId
        val volume = docId.substring(0, colon)
        val relative = docId.substring(colon + 1)
        val label = if (volume.equals("primary", ignoreCase = true)) "Internal storage" else "SD card ($volume)"
        return if (relative.isEmpty()) label else "$label / $relative"
    }

    companion object {
        const val CAPABILITY_ID = "multi-device-sync"

        // The background link's claim on the foreground service. Ids kept from the old
        // SyncLinkService so the user's notification-channel settings carry over.
        private const val LINK_OWNER = "sync-link"
        private const val LINK_NOTIFICATION_ID = 7421
        private const val LINK_CHANNEL_ID = "eevdf_sync_link"

        // The ping's claim on the foreground service, held only while a ping runs.
        private const val PING_OWNER = "sync-ping"
        private const val PING_NOTIFICATION_ID = 7422
        private const val PING_LISTEN_OWNER = "sync-ping-listen"
        private const val PING_LISTEN_NOTIFICATION_ID = 7423
        private const val PING_CHANNEL_ID = "eevdf_sync_ping"

        private const val PREFS = "eevdf_sync"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_FOLDER = "folder_uri"
        private const val KEY_PEER = "peer_id"
        private const val KEY_JOIN_MODE = "join_mode"
        private const val KEY_LEGACY_DONE = "legacy_migrated"

        private const val POLL_MS = 10_000L
        /** Folder look interval while the Tool tab is open, and the step the wait is cut into. */
        private const val FAST_POLL_MS = 1_500L
        private const val POLL_TICK_MS = 500L
        private const val PING_LOG_FILE = "multiuser-ping-log.tsv"
        /**
         * How often to try the other phone when there is no link, at best and
         * at worst (doubling on each failure). Slow on purpose: a phone dials
         * the moment its app opens, so retries only matter when the other
         * phone was out of range, and every attempt wakes the radio.
         */
        private const val BT_RETRY_MIN_MS = 30L * 1000L
        private const val BT_RETRY_MAX_MS = 5L * 60L * 1000L
        /** One byte on an idle link this often, so a dead link is noticed. */
        private const val BT_KEEPALIVE_MS = 25L * 1000L
        /** Saves this close together go across as one round. */
        private const val BT_EVENT_DEBOUNCE_MS = 400L
        /** Random wait before dialling on app open, so two phones opened together rarely dial at the same instant. */
        private const val BT_DIAL_JITTER_MS = 1_500L
        /** A link with no bytes moving for this long is dropped. */
        private const val BT_STALL_MS = 20L * 1000L
        /** Above this, running timers would visibly disagree between the phones. */
        private const val BT_CLOCK_WARN_MS = 2_000L

        /** How far back to look for a run credited on both phones. */
        private const val DEDUPE_WINDOW_MS = 48L * 60L * 60L * 1000L

        private const val PUSH_QUIET_MS = 5L * 60L * 1000L
        private const val PUSH_MAX_WAIT_MS = 15L * 60L * 1000L
        private const val KEEP_SAFETY_COPIES = 5
    }
}
