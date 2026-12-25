package com.eevdf.capabilities.multidevicesync.logic

import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import com.eevdf.kernel.clock.Clock
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The live Bluetooth links to the chosen devices (taken out of `sync-coordinator.kt` in 7.75.0, when one partner became several).
 *
 * A link stays open while the app is on screen on both devices ([DeviceSession]). A change here is written to the folder about 0.4 s
 * after the save and the linked devices are told at once. What one device brings is passed on to the others, so devices that never meet
 * still get each other's changes. Which links may be open together is decided by [LinkTable].
 *
 * Battery: between changes a link is silent except for a one-byte keep-alive every [KEEPALIVE_MS]. A device dials the moment its app
 * opens, so missing ones are only tried again rarely, each on its own clock ([RETRY_FIRST_MS] doubling to [RETRY_MAX_MS]), one at a time:
 * every attempt wakes the radio.
 */
internal class PhoneLinks(
    private val link: BluetoothLink,
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** The coordinator's one lock: a round never overlaps a local sync, a restore or another round. */
    private val lock: Mutex,
    private val folder: () -> SyncFolder?,
    private val name: () -> String,
    private val steady: () -> DeviceExchange.Steady,
    private val ready: (SyncFolder.DeviceSettings?) -> Boolean,
    private val mayDial: () -> Boolean,
    private val onRound: (DeviceExchange.Result) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onFailure: suspend (String) -> Unit,
) {
    private class Retry(@Volatile var lastMs: Long = 0L, @Volatile var waitMs: Long = RETRY_FIRST_MS)

    private val table = LinkTable<DeviceSession>(TURN_MS, clock::nowEpochMillis, { it.isOpen }, { it.close() })
    private val retries = ConcurrentHashMap<String, Retry>()
    /** Devices that answered but were linked elsewhere: not asked again while this device has another link. */
    private val refused: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val dialing = AtomicBoolean(false)
    private var listenJob: Job? = null
    @Volatile private var server: BluetoothServerSocket? = null

    fun anyOpen(): Boolean = table.open().isNotEmpty()
    fun linkedTo(device: String): Boolean = table.open().any { it.peer?.deviceId == device }

    /** Something was written to the folder: tell every linked device. */
    fun requestRound() = table.open().forEach { it.requestRound() }

    /** Listens while the app is on screen, and dials the chosen devices once straight away. One at a time: two listeners would lose one. */
    @Synchronized fun start() {
        if (listenJob?.isActive == true) return
        if (!ready(settings())) return
        listenJob = scope.launch {
            var mine: BluetoothServerSocket? = null
            try {
                val socketServer = link.listen().also { mine = it }
                server = socketServer
                // The app was opened, or Bluetooth came back: the moment the other devices are most likely waiting.
                retries.clear()
                refused.clear()
                scope.launch {
                    delay((0L..DIAL_JITTER_MS).random())
                    connect(force = true)
                }
                if (!anyOpen()) onStatus("Waiting for ${names(settings()?.peers.orEmpty())}")
                while (isActive) {
                    val socket = socketServer.accept() // blocks; ends when stop() closes the server
                    val address = link.remoteAddress(socket)
                    // Only a device chosen on this side may connect.
                    if (address == null || settings()?.peers.orEmpty().none { it.address.equals(address, ignoreCase = true) }) close(socket)
                    else run(socket, address, initiator = false)
                }
            } catch (_: IOException) {
                // closed by stop(), or Bluetooth switched off
            } finally {
                if (server === mine) server = null   // after a quick stop and start it is the next one's
            }
        }
    }

    @Synchronized fun stop() {
        try { server?.close() } catch (_: IOException) { }
        server = null
        listenJob?.cancel()
        listenJob = null
        table.open().forEach { it.close() }
    }

    /** "Sync now": the linked devices at once, and the missing ones are tried again. */
    fun syncNow() {
        requestRound()
        retries.clear()
        scope.launch { connect(force = true) }
    }

    /** Dials the chosen devices that have no link and whose time it is, one after another. */
    suspend fun connect(force: Boolean = false) {
        val s = settings() ?: return
        if (!ready(s) || !mayDial()) return
        // Listening ended when Bluetooth went off. Called every few seconds, so it is picked up again soon after Bluetooth is back (7.75.2).
        if (listenJob?.isActive != true) { start(); return }
        if (!dialing.compareAndSet(false, true)) return
        try {
            for (peer in s.peers) {
                if (table.has(peer.deviceId, peer.address) || table.wouldRefuse(s.id, peer.deviceId)) continue
                if (peer.address in refused && anyOpen()) continue
                val retry = retries.getOrPut(peer.address) { Retry() }
                val now = clock.nowEpochMillis()
                if (!force && now - retry.lastMs < retry.waitMs) continue
                val first = retry.lastMs == 0L
                retry.lastMs = now
                // Longer each time; a completed round sets it back. A device that is away, or keeps refusing, costs little.
                if (!first) retry.waitMs = minOf(retry.waitMs * 2, RETRY_MAX_MS)
                val socket = try {
                    link.connect(peer.address)
                } catch (_: IOException) {
                    // Out of range, Bluetooth off there, or the app not open there. Routine: no entry in the bus log.
                    if (!anyOpen()) onStatus("Not reachable — is the app open on ${names(s.peers)}?")
                    continue
                }
                if (table.has(peer.deviceId, peer.address)) close(socket) else run(socket, peer.address, initiator = true)
            }
        } finally {
            dialing.set(false)
        }
    }

    /** Starts a live session on [socket]; returns at once. */
    private fun run(socket: BluetoothSocket, address: String, initiator: Boolean) {
        scope.launch {
            val dir = folder()
            if (dir == null) { close(socket); return@launch }
            val myId = dir.deviceId()
            val lastProgress = AtomicLong(clock.nowEpochMillis())
            val inRound = AtomicBoolean(false)
            val exchange = DeviceExchange(dir, name(), clock::nowEpochMillis, steady) { lastProgress.set(clock.nowEpochMillis()) }
            val holder = arrayOfNulls<DeviceSession>(1)
            var asked = 0
            var askedAt = 0L
            val session = DeviceSession(
                exchange = exchange,
                initiator = initiator,
                input = socket.inputStream,
                output = socket.outputStream,
                closeLink = { close(socket) },
                onConnected = { peer ->
                    table.add(holder[0]!!, myId, peer.deviceId, address, dialer = if (initiator) myId else peer.deviceId)
                        .also { kept -> if (kept) remember(dir, address, peer.deviceId) }
                },
                aroundRound = { body ->
                    runBlocking {
                        lock.withLock {
                            lastProgress.set(clock.nowEpochMillis()); inRound.set(true)
                            try { body() } finally { inRound.set(false) }
                        }
                    }
                },
                onRound = { r ->
                    retries.remove(address)
                    refused.remove(address)
                    showOpen()
                    onRound(r)
                    // Something was sent: one more short round shows whether it arrived. Not endlessly, should a file never be accepted.
                    val now = clock.nowEpochMillis()
                    if (r.confirmed != null || now - askedAt > ASK_AGAIN_MS) asked = 0
                    if (r.confirmed == null && asked < ASK_TIMES) { asked++; askedAt = now; holder[0]?.requestRound() }
                    // Pass on what this device brought.
                    if (r.filesReceived > 0) table.openExcept(r.remoteDevice).forEach { it.requestRound() }
                },
                keepAliveMs = KEEPALIVE_MS,
            )
            holder[0] = session
            // A round whose bytes stop moving is cut off; it resumes on the next link. The other device may be busy with a third one.
            val patience = if (dir.deviceSettings().peers.size > 1) STALL_MANY_MS else STALL_MS
            val watchdog = launch {
                while (isActive) {
                    delay(2_000L)
                    if (inRound.get() && clock.nowEpochMillis() - lastProgress.get() > patience) { session.close(); break }
                }
            }
            var failure: String? = null
            try {
                session.run()
            } catch (e: DeviceExchange.ProtocolException) {
                failure = "The other device: ${e.message}"
            } catch (_: Exception) {
                // the link ended: other app closed, out of range, Bluetooth off
            } finally {
                watchdog.cancel()
                if (table.remove(session)) {
                    if (session.rounds > 0) retries[address] = Retry(clock.nowEpochMillis())
                    else {
                        // Refused: linked elsewhere. Its wait grows only while this device has another link; alone, it keeps asking.
                        refused += address
                        if (anyOpen()) retries.getOrPut(address) { Retry() }.lastMs = clock.nowEpochMillis()
                        else retries[address] = Retry(clock.nowEpochMillis())
                    }
                    if (anyOpen()) showOpen()
                    else onStatus(failure ?: "Disconnected — reconnects when the app is open on both devices")
                }
            }
            failure?.let { onFailure(it) }
        }
    }

    private fun showOpen() = onStatus("Connected to ${table.open().mapNotNull { it.peer?.name }.joinToString()} — changes go across within a second or two")

    private fun remember(dir: SyncFolder, address: String, device: String) {
        try {
            val s = dir.deviceSettings()
            val peers = s.peers.map { if (it.address.equals(address, ignoreCase = true)) it.copy(deviceId = device) else it }
            if (peers != s.peers) dir.saveDeviceSettings(s.copy(peers = peers))
        } catch (_: Exception) { }
    }

    private fun settings(): SyncFolder.DeviceSettings? = try { folder()?.deviceSettings() } catch (_: Exception) { null }
    private fun names(peers: List<SyncFolder.PeerDevice>) = peers.joinToString { it.name }.ifEmpty { "the other devices" }
    private fun close(socket: BluetoothSocket) { try { socket.close() } catch (_: IOException) { } }

    private companion object {
        const val RETRY_FIRST_MS = 10L * 1000L
        const val RETRY_MAX_MS = 5L * 60L * 1000L
        /** One byte on an idle link this often, so a dead link is noticed. */
        const val KEEPALIVE_MS = 25L * 1000L
        /** Random wait before dialling on app open, so devices opened together rarely dial at the same instant. */
        const val DIAL_JITTER_MS = 1_500L
        const val ASK_TIMES = 3
        const val ASK_AGAIN_MS = 60L * 1000L
        /** A round with no bytes moving for this long is dropped. */
        const val STALL_MS = 20L * 1000L
        const val STALL_MANY_MS = 60L * 1000L
        /** How long a link may keep its place while another device is waiting for it. */
        const val TURN_MS = 60L * 1000L
    }
}
