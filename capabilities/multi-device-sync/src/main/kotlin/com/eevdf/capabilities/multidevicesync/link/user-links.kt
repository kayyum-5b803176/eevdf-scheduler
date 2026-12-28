package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.clock.Clock
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/**
 * The exchanges with the other users of this phone (7.86.0). Unlike [PhoneLinks] nothing stays open: when there is something new, each
 * user is connected to, the folders are compared and copied ([DeviceExchange]), and the connection is closed. A phone puts an app in the
 * background to sleep, which no open link survives; a new message wakes it.
 *
 * **Who takes part.** A user whose sync folder is inside the app ([own]) looks for the others by itself. One with the folder on the SD
 * card answers, and from then on also tells those it met; two users of one card have nothing to exchange and forget each other.
 *
 * **Never stuck.** Both sides hold their sync lock during an exchange. The side that is called takes its lock first and says so; the
 * caller holds nothing while it waits for that. When two users call each other at the same moment, the one with the smaller number goes
 * on and the other call is dropped: one exchange carries both directions. Whatever still ends in a circle (three users, or Bluetooth in
 * between) is cut off after [STALL_MS] without progress and tried again.
 */
internal class UserLinks(
    private val line: UserLine,
    private val channels: DeviceChannels,
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** The coordinator's one lock. */
    private val lock: Mutex,
    private val me: Int,
    private val syncEnabled: () -> Boolean,
    private val own: () -> Boolean,
    private val memory: Memory,
    private val openExchange: ((Long) -> Unit) -> DeviceExchange?,
    private val onRound: (user: Int, DeviceExchange.Result) -> Unit,
) {
    /** The users met before, kept over an app start. */
    interface Memory { var users: Set<Int> }

    /** A user that has something to get. [tries] counts the failures in a row. */
    private class Owed(@Volatile var tries: Int = 0)
    private enum class Busy { CALLING, ANSWERING }

    private val owed = ConcurrentHashMap<Int, Owed>()
    private val busy = HashMap<Int, Busy>()
    private val lastMs = ConcurrentHashMap<Int, Long>()

    fun isOn(): Boolean = syncEnabled() && (own() || memory.users.isNotEmpty())

    suspend fun allowed(): Boolean = line.allowed()

    /** The known users and when each last exchanged with this one; 0 = not since the app started. */
    fun seen(): Map<Int, Long> = memory.users.sorted().associateWith { lastMs[it] ?: 0L }

    /** The app was opened: gets what the others have, and finds users not met before. */
    fun start() {
        if (!isOn()) return
        changed()
        if (own()) scope.launch { line.users().filter { it !in memory.users }.forEach { owe(it) } }
    }

    /** Something new is in the folder. [except]: the user that brought it. */
    fun changed(except: Int? = null) { if (isOn()) memory.users.filter { it != except }.forEach { owe(it) } }

    /** Another user connected: connection [id]. */
    fun arrived(id: Long, user: Int) {
        scope.launch {
            if (!syncEnabled() || !beginAnswer(user)) { line.drop(id); return@launch }
            try { exchange(id, user, calling = false) } catch (_: IOException) { /* the caller tries again */ } finally { end(user, Busy.ANSWERING) }
        }
    }

    private fun owe(user: Int) {
        owed[user] = Owed()
        scope.launch { call(user) }
    }

    private suspend fun call(user: Int) {
        // An exchange with this user is under way: when it ends, this one follows.
        if (!beginCall(user)) return
        val mine = owed.remove(user)
        var failed = false
        try {
            if (mine != null) exchange(line.connect(user), user, calling = true)
        } catch (_: IOException) {
            // Not running, sync off there, or cut off. What changed since then counts as a new reason, with its tries from the start.
            failed = true
            mine!!.tries++
            if (mine.tries < TRIES) owed.putIfAbsent(user, mine)
        } finally {
            end(user, Busy.CALLING, waitMs = if (failed) (RETRY_MS shl (mine!!.tries - 1)) + (0L..RETRY_MS / 2).random() else 0L)
        }
    }

    @Synchronized private fun beginCall(user: Int): Boolean = if (user in busy) false else { busy[user] = Busy.CALLING; true }

    /** False when this user calls that one right now and has the smaller number. */
    @Synchronized private fun beginAnswer(user: Int): Boolean {
        if (busy[user] == Busy.CALLING) return me > user
        busy[user] = Busy.ANSWERING
        return true
    }

    private fun end(user: Int, what: Busy, waitMs: Long = 0L) {
        synchronized(this) { if (busy[user] == what) busy.remove(user) }
        if (owed.containsKey(user)) scope.launch { delay(waitMs); if (owed.containsKey(user)) call(user) }
    }

    @Throws(IOException::class)
    private suspend fun exchange(id: Long, user: Int, calling: Boolean) {
        val channel = channels.open(id) ?: throw IOException("the connection is gone")
        val until = AtomicLong(clock.nowEpochMillis() + LOCK_MS)
        val watchdog = scope.launch {
            while (isActive) { delay(500L); if (clock.nowEpochMillis() > until.get()) { channel.close(); break } }
        }
        var locked = false
        val result = try {
            // The called side is ready when it holds its lock.
            if (calling && channel.input.read() != READY) throw IOException("the other user is busy")
            locked = take(if (calling) STALL_MS else LOCK_MS)
            if (!locked) throw IOException("busy here")
            until.set(clock.nowEpochMillis() + STALL_MS)
            val exchange = openExchange { until.set(clock.nowEpochMillis() + STALL_MS) } ?: throw IOException("no sync folder")
            if (!calling) { channel.output.write(READY); channel.output.flush() }
            exchange.run(calling, channel.input, channel.output)
        } catch (e: DeviceExchange.ProtocolException) {
            // Two users of one SD card, or another version of the app: nothing to do together.
            memory.users -= user
            return
        } finally {
            if (locked) lock.unlock()
            watchdog.cancel()
            channel.close()
        }
        lastMs[user] = clock.nowEpochMillis()
        synchronized(this) { if (user !in memory.users) memory.users += user }
        onRound(user, result)
    }

    /** The lock, or false after [waitMs]. Asks again and again, because a wait with a time limit can end with the lock taken and nobody knowing. */
    private suspend fun take(waitMs: Long): Boolean {
        val until = clock.nowEpochMillis() + waitMs
        while (!lock.tryLock()) { if (clock.nowEpochMillis() > until) return false; delay(20L) }
        return true
    }

    private companion object {
        const val READY = 1
        /** How long the called side may be busy, for example with a long first sync. */
        const val LOCK_MS = 60_000L
        /** An exchange with no bytes moving for this long is cut off. */
        const val STALL_MS = 8_000L
        /** Doubles with each failure in a row, so the last wait is about four minutes. Then only a new change or opening the app tries again. */
        const val RETRY_MS = 2_000L
        const val TRIES = 8
    }
}
