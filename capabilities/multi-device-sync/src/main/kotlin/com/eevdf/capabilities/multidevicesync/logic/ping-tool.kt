package com.eevdf.capabilities.multidevicesync.logic

import com.eevdf.kernel.clock.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the Tool tab shows about THIS user's ping. */
data class PingUi(
    val running: Boolean = false,
    /** The number of the last ping sent in this run (0 before the first). */
    val seq: Long = 0L,
    val intervalSec: Int = 5,
    /** Why it is stopped, when it stopped by itself ("Stopped after 10 min (#120)"); null otherwise. */
    val note: String? = null,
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
            if (!syncEnabled()) {
                _ui.value = _ui.value.copy(running = false, note = "Switch Multiuser Sync on first")
                return
            }
            val interval = intervalSec.coerceIn(1, 60)
            _ui.value = PingUi(running = true, seq = 0L, intervalSec = interval, note = null)
            keepAlive(true)
            job = scope.launch { runLoop(interval) }.also { started ->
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

    private suspend fun runLoop(interval: Int) {
        val me = memberId()
        val startedAt = clock.nowEpochMillis()
        // Numbers keep counting across runs, so a receiver can tell "started again" from "missed some".
        var seq = runCatching { PingState(database()).own(me)?.seq }.getOrNull() ?: 0L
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
                if (!syncEnabled()) {
                    reason = "Stopped — sync is off"
                    break
                }
                seq++
                val ok = send(me, seq, now, running = true)
                _ui.value = _ui.value.copy(seq = seq)
                if (ok) {
                    failedInRow = 0
                    if (failedTotal > 0) _ui.value = _ui.value.copy(note = "$failedTotal write(s) failed earlier in this run")
                } else {
                    failedInRow++
                    failedTotal++
                    val min = ((clock.nowEpochMillis() - startedAt) / 60_000L)
                    val why = failureReason()?.let { " — $it" } ?: ""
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
            withContext(NonCancellable) { send(me, seq, clock.nowEpochMillis(), running = false) }
            _ui.value = _ui.value.copy(running = false, note = null)
            throw e
        }
        // Ended by itself: best effort to tell the others (the folder may be the very problem).
        send(me, seq, clock.nowEpochMillis(), running = false)
        _ui.value = _ui.value.copy(running = false, note = reason)
    }

    /** Writes this user's row and pushes it. False if either step failed. */
    private suspend fun send(me: String, seq: Long, now: Long, running: Boolean): Boolean = try {
        lock.withLock {
            PingState(database()).write(
                PingRow(member = me, name = memberName(), phone = phoneId(), seq = seq, sentAt = now, running = running)
            )
        }
        push()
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
            publish(rows)
        }
    }

    /** Reads the other users' latest rows into the sender cards without logging anything (used at start-up). */
    suspend fun refresh() {
        val rows = runCatching { PingState(database()).rows() }.getOrNull() ?: return
        logLock.withLock { publish(rows) }
    }

    fun clearLog() {
        scope.launch {
            logLock.withLock {
                log.clear(clock.nowEpochMillis())
                _log.value = _log.value.copy(entries = emptyList())
            }
        }
    }

    private fun publish(rows: List<PingRow>) {
        val me = memberId()
        _log.value = PingLogState(
            entries = log.all(),
            senders = rows.filter { it.member != me }
                .map { PingSenderState(it.member, it.name, it.seq, it.sentAt, it.running) }
                .sortedBy { it.name },
        )
    }

    companion object {
        const val MAX_RUN_MS = 10L * 60L * 1000L
        const val MAX_FAILURES_IN_ROW = 5
    }
}
