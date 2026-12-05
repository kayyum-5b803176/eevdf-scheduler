package com.eevdf.capabilities.multidevicesync.logic

import com.eevdf.kernel.clock.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How a ping travels between Android users. */
enum class PingTransport {
    /** `shared_ping` through the sync folder (the shared SD card). */
    SYNC,
    /** The phone's global settings: no SD card, no sync needed. */
    GLOBAL,
}

/** What the Tool tab shows about THIS user's ping. */
data class PingUi(
    val running: Boolean = false,
    /** The number of the last ping sent in this run (0 before the first). */
    val seq: Long = 0L,
    val intervalSec: Int = 5,
    /** Why it is stopped, when it stopped by itself ("Stopped after 10 min (#120)"); null otherwise. */
    val note: String? = null,
    /** How the next ping is sent. Chosen on the Tool tab; kept here so it survives the screen being recreated. */
    val transport: PingTransport = PingTransport.SYNC,
    /** True while "listen in background" is on (global-setting pings are watched even when the app is not on screen). */
    val listening: Boolean = false,
    val listenNote: String? = null,
    /** What stops the global-setting transport from sending (missing adb permission), or null. */
    val globalProblem: String? = null,
)

/** Another user's latest ping, for the sender cards. */
data class PingSenderState(
    val member: String,
    val name: String,
    val seq: Long,
    val sentAt: Long,
    val running: Boolean,
)

/** What the Tool tab shows about the other users. */
data class PingLogState(
    /** Newest first. */
    val entries: List<PingEntry> = emptyList(),
    val senders: List<PingSenderState> = emptyList(),
)

/**
 * Multiuser ping: send (own row, every few seconds) and receive (log what other users sent).
 *
 * ── Send ─────────────────────────────────────────────────────────────────────
 * [start] writes this user's row in `shared_ping` and pushes it to the sync folder at once ([push] — the coordinator's
 * immediate push, which also asks a live Bluetooth link for a round). It repeats every interval and stops by itself
 * after [MAX_RUN_MS], when sync is switched off, or when the folder cannot be written — so a forgotten ping never writes
 * to the card for ever. The loop belongs to the sync coordinator's scope, not to the screen, and a run holds a claim on
 * the shared foreground service ([keepAlive]) so the process is not frozen when the user switches to another Android
 * user. Without that claim a backgrounded process stops sending after a few seconds.
 *
 * ── Receive ──────────────────────────────────────────────────────────────────
 * After every merge that brought `shared_ping` changes the coordinator calls [afterMerge]; the pure [PingReceiver]
 * decides what is new and the entries go into this user's private [PingLog].
 *
 * Nothing here touches tasks, alarms or the bus.
 */
class PingTool internal constructor(
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** The sync lock: the shared-table write never overlaps a sync, a restore or a Bluetooth round. */
    private val lock: Mutex,
    private val syncEnabled: () -> Boolean,
    private val database: () -> SyncDb,
    /** This user's sync member id. */
    private val memberId: () -> String,
    private val memberName: () -> String,
    /** This phone's id (the sync folder's), or null when no folder is set. */
    private val phoneId: () -> String?,
    /** Writes the outbox to the folder now; false when that failed. */
    private val push: suspend () -> Boolean,
    private val appOnScreen: () -> Boolean,
    store: PingLogStore,
    private val maxRunMs: Long = MAX_RUN_MS,
    /**
     * Called with true when a ping run starts and false when it ends, however it ends. The coordinator turns it into a
     * claim on the shared foreground service, which is what keeps this app's process running while the user is
     * switched to another Android user (a plain coroutine would be frozen with the cached process).
     */
    private val keepAlive: (Boolean) -> Unit = {},
    /** Why the last push failed (the folder's own error text), or null when unknown. Read right after a failed push. */
    private val failureReason: () -> String? = { null },
    /** A run gives up after this many writes in a row fail; a single failed write is just noted and retried. */
    private val maxFailuresInRow: Int = MAX_FAILURES_IN_ROW,
    /** The global-setting transport; null where the platform offers none. */
    private val global: GlobalPingChannel? = null,
    /** Like [keepAlive], for "listen in background". */
    private val listenKeepAlive: (Boolean) -> Unit = {},
    /** "Listen in background" switches itself off after this long, so it is never left on by accident. */
    private val maxListenMs: Long = MAX_LISTEN_MS,
) {
    private val log = PingLog(store)
    private val logLock = Mutex()

    private val _ui = MutableStateFlow(PingUi())
    val ui: StateFlow<PingUi> = _ui.asStateFlow()

    private val _log = MutableStateFlow(PingLogState(entries = log.all()))
    val logState: StateFlow<PingLogState> = _log.asStateFlow()

    private val gate = Any()
    private var job: Job? = null

    // ── Send ──────────────────────────────────────────────────────────────────

    fun start(intervalSec: Int) {
        synchronized(gate) {
            if (job?.isActive == true) return
            val transport = _ui.value.transport
            if (transport == PingTransport.SYNC && !syncEnabled()) {
                _ui.value = _ui.value.copy(running = false, note = "Switch Multiuser Sync on first")
                return
            }
            if (transport == PingTransport.GLOBAL) {
                val problem = if (global == null) "Global setting is not available here" else global.problem()
                if (problem != null) {
                    _ui.value = _ui.value.copy(running = false, note = problem, globalProblem = problem)
                    return
                }
            }
            val interval = intervalSec.coerceIn(1, 60)
            _ui.value = _ui.value.copy(running = true, seq = 0L, intervalSec = interval, note = null)
            keepAlive(true)
            job = scope.launch { runLoop(interval, transport) }.also { started ->
                // A Stop that arrives before the loop has begun cancels it without running any of its own cleanup.
                started.invokeOnCompletion {
                    if (_ui.value.running) _ui.value = _ui.value.copy(running = false)
                    keepAlive(false)
                }
            }
        }
    }

    /** Stops pinging; the loop writes a final "stopped" row so the other users see it end. */
    fun stop() {
        synchronized(gate) { job?.cancel() }
    }

    private suspend fun runLoop(interval: Int, transport: PingTransport) {
        val viaGlobal = transport == PingTransport.GLOBAL
        val me = if (viaGlobal) "" else memberId()
        val startedAt = clock.nowEpochMillis()
        // Numbers keep counting across runs, so a receiver can tell "started again" from "missed some".
        var seq = (if (viaGlobal) runCatching { global?.own()?.seq }.getOrNull()
                   else runCatching { PingState(database()).own(me)?.seq }.getOrNull()) ?: 0L
        var reason: String? = null
        var failedInRow = 0
        var failedTotal = 0
        try {
            while (true) {
                val now = clock.nowEpochMillis()
                if (now - startedAt >= maxRunMs) {
                    reason = "Stopped after ${maxRunMs / 60_000L} min (#$seq)"
                    break
                }
                if (!viaGlobal && !syncEnabled()) {
                    reason = "Stopped — sync is off"
                    break
                }
                seq++
                val ok = send(me, seq, now, running = true, viaGlobal)
                _ui.value = _ui.value.copy(seq = seq)
                if (ok) {
                    failedInRow = 0
                    if (failedTotal > 0) _ui.value = _ui.value.copy(note = "$failedTotal write(s) failed earlier in this run")
                } else {
                    failedInRow++
                    failedTotal++
                    val min = ((clock.nowEpochMillis() - startedAt) / 60_000L)
                    val why = (if (viaGlobal) global?.lastError else failureReason())?.let { " — $it" } ?: ""
                    _ui.value = _ui.value.copy(
                        note = "Write #$seq failed after ${min} min (${failedInRow} in a row)$why" +
                            if (failedInRow < maxFailuresInRow) " — retrying" else "",
                    )
                    if (failedInRow >= maxFailuresInRow) {
                        reason = _ui.value.note?.removeSuffix(" — retrying")?.let { "Stopped — $it" }
                            ?: "Stopped — could not write to the sync folder"
                        break
                    }
                }
                delay(interval * 1000L)
            }
        } catch (e: CancellationException) {
            // The user pressed Stop. Tell the others, even though this coroutine is being cancelled.
            withContext(NonCancellable) { send(me, seq, clock.nowEpochMillis(), running = false, viaGlobal) }
            _ui.value = _ui.value.copy(running = false, note = null)
            throw e
        }
        // Ended by itself: best effort to tell the others (the folder may be the very problem).
        send(me, seq, clock.nowEpochMillis(), running = false, viaGlobal)
        _ui.value = _ui.value.copy(running = false, note = reason)
    }

    /** Writes this user's row and pushes it. False if either step failed. */
    private suspend fun send(me: String, seq: Long, now: Long, running: Boolean, viaGlobal: Boolean): Boolean = try {
        if (viaGlobal) {
            global?.send(seq, now, running, memberName()) ?: false
        } else {
            lock.withLock {
                PingState(database()).write(
                    PingRow(member = me, name = memberName(), phone = phoneId(), seq = seq, sentAt = now, running = running)
                )
            }
            push()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    // ── Receive ───────────────────────────────────────────────────────────────

    /** Call after a merge brought changes to `shared_ping`: logs whatever is new. */
    suspend fun afterMerge() {
        val rows = runCatching { PingState(database()).rows() }.getOrNull() ?: return
        logLock.withLock {
            val entries = PingReceiver.process(
                rows = rows,
                me = memberId(),
                myPhone = phoneId(),
                now = clock.nowEpochMillis(),
                receiverState = if (appOnScreen()) "app open" else "app in background",
                log = log,
            )
            log.add(entries)
            syncRows = rows
            publish()
        }
    }

    /** Reads the other users' latest rows into the sender cards without logging anything (used at start-up). */
    suspend fun refresh() {
        val rows = runCatching { PingState(database()).rows() }.getOrNull() ?: return
        logLock.withLock { syncRows = rows; publish() }
    }

    fun clearLog() {
        scope.launch {
            logLock.withLock {
                log.clear(clock.nowEpochMillis())
                _log.value = _log.value.copy(entries = emptyList())
            }
        }
    }

    @Volatile private var syncRows: List<PingRow> = emptyList()
    @Volatile private var globalRows: List<PingRow> = emptyList()

    private fun publish() {
        val me = runCatching { memberId() }.getOrDefault("")
        _log.value = PingLogState(
            entries = log.all(),
            senders = (syncRows.filter { it.member != me } + globalRows)
                .map { PingSenderState(it.member, it.name, it.seq, it.sentAt, it.running) }
                .sortedBy { it.name },
        )
    }

    // ── Global-setting transport: sending options, and watching for pings ─────

    /** Chooses how the next ping is sent. Ignored while a ping is running. */
    fun setTransport(t: PingTransport) {
        synchronized(gate) {
            if (job?.isActive == true) return
            _ui.value = _ui.value.copy(transport = t, note = null)
        }
        refreshSetup()
    }

    /** Re-checks whether this user may write global settings (the adb permission may have been granted meanwhile). */
    fun refreshSetup() {
        _ui.value = _ui.value.copy(globalProblem = global?.problem() ?: "Global setting is not available here")
    }

    @Volatile private var screenWatch = false
    @Volatile private var backgroundListen = false
    @Volatile private var listenStartedAt = 0L
    private var watchJob: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val seenAtStart = HashMap<String, Long>()

    /** The Tool tab is on screen: watch the global settings for other users' pings. */
    fun setScreenWatch(on: Boolean) {
        screenWatch = on
        updateWatch()
    }

    /**
     * "Listen in background": keep watching while this user is switched away. Holds a foreground-service claim
     * ([listenKeepAlive]) so the process is not frozen, and switches itself off after [maxListenMs].
     */
    fun setBackgroundListen(on: Boolean, note: String? = null) {
        synchronized(gate) {
            if (backgroundListen == on) {
                if (note != null) _ui.value = _ui.value.copy(listenNote = note)
                return
            }
            backgroundListen = on
            if (on) listenStartedAt = clock.nowEpochMillis()
            _ui.value = _ui.value.copy(listening = on, listenNote = note)
        }
        listenKeepAlive(on)
        updateWatch()
    }

    /** Android refused to run the listening service. */
    fun listenRefused() = setBackgroundListen(false, "Android refused to keep the app running — open the app and try again")

    private fun updateWatch() {
        synchronized(gate) {
            val need = global != null && (screenWatch || backgroundListen)
            if (need && watchJob?.isActive != true) {
                watchJob = scope.launch { watchLoop() }
            } else if (!need) {
                watchJob?.cancel()
                watchJob = null
            }
        }
    }

    private suspend fun watchLoop() {
        val ch = global ?: return
        // A change in any global setting wakes the loop at once; the timeout is the safety net if one is missed.
        val stopObserving = ch.observe { wake.trySend(Unit) }
        try {
            seenAtStart.clear()
            var first = true
            while (true) {
                pollGlobal(first)
                first = false
                if (backgroundListen && clock.nowEpochMillis() - listenStartedAt >= maxListenMs) {
                    setBackgroundListen(false, "Stopped listening after ${maxListenMs / 60_000L} min")
                    if (!screenWatch) return
                }
                withTimeoutOrNull(WATCH_MS) { wake.receive() }
            }
        } finally {
            stopObserving()
        }
    }

    /**
     * Reads the other users' global-setting rows. What was already there when watching began is only shown on the
     * sender cards — a sender that was killed leaves a stale "running" row that must not be logged as a new ping.
     */
    private suspend fun pollGlobal(first: Boolean) {
        val rows = runCatching { global?.readOthers() }.getOrNull() ?: return
        logLock.withLock {
            if (first) rows.forEach { seenAtStart[it.member] = it.sentAt }
            val fresh = rows.filter { it.sentAt > (seenAtStart[it.member] ?: 0L) }
            val entries = PingReceiver.process(
                rows = fresh,
                me = "",
                myPhone = GlobalPingCodec.DEVICE,
                now = clock.nowEpochMillis(),
                receiverState = if (appOnScreen()) "app open" else "app in background",
                log = log,
            )
            log.add(entries)
            globalRows = rows
            publish()
        }
    }

    companion object {
        const val MAX_RUN_MS = 10L * 60L * 1000L
        const val MAX_FAILURES_IN_ROW = 5
        const val MAX_LISTEN_MS = 30L * 60L * 1000L
        const val WATCH_MS = 2_000L
    }
}
