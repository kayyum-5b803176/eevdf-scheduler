package com.eevdf.capabilities.bluetooth

import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.eevdf.kernel.network.CoreRouter
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The bytes of one open connection. [close] may be called from any thread and ends both streams at both devices. */
class BluetoothConnection internal constructor(val input: InputStream, val output: OutputStream, private val onClose: () -> Unit) {
    fun close() = onClose()
}

/**
 * Waits for devices, connects to them and holds what is open, by number. It never decides who may connect or when: a connection made
 * here is offered by its number, and one that nobody opens within [UNCLAIMED_MS] is closed.
 *
 * Made once by the composition layer, at app start.
 */
class BluetoothConnections(context: Context, net: CoreRouter) {
    private val radio = BluetoothRadio(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val desk = BluetoothEndpoints(net, radio, this)
    private val waiting = ConcurrentHashMap<Long, BluetoothSocket>()
    private val lastId = AtomicLong(0)
    @Volatile private var server: BluetoothServerSocket? = null

    internal val isListening: Boolean get() = server != null

    init {
        desk.serve()
        radio.watch { scope.launch { desk.reportRadio() } }
    }

    /**
     * The bytes of connection [id], once: the caller owns them from now on and closes them. Null when there is no such connection (any
     * more). The one thing here that is not asked by message, see the manifest.
     */
    fun open(id: Long): BluetoothConnection? {
        val socket = waiting.remove(id) ?: return null
        return try {
            BluetoothConnection(socket.inputStream, socket.outputStream) { close(socket) }
        } catch (_: IOException) {
            close(socket)
            null
        }
    }

    /** Listens until [stopListening] or Bluetooth goes off. One at a time: a second call while it listens changes nothing. */
    @Synchronized @Throws(IOException::class)
    internal fun startListening(name: String, service: UUID) {
        if (server != null) return
        val mine = radio.listen(name, service)
        server = mine
        scope.launch {
            try {
                while (true) {
                    val socket = mine.accept()   // blocks; ends when it is closed
                    val address = radio.addressOf(socket)
                    if (address == null) close(socket) else desk.reportConnection(hold(socket), address, service)
                }
            } catch (_: IOException) {
                // closed by stopListening(), or Bluetooth switched off
            } finally {
                if (endedByItself(mine)) desk.reportRadio()
            }
        }
    }

    @Synchronized internal fun stopListening() {
        val open = server
        server = null
        try { open?.close() } catch (_: IOException) { }
    }

    /** After a quick stop and start [server] is the next one's, and that one goes on. */
    @Synchronized private fun endedByItself(mine: BluetoothServerSocket): Boolean {
        if (server !== mine) return false
        server = null
        try { mine.close() } catch (_: IOException) { }
        return true
    }

    /** Blocks until connected; the connection's number. */
    @Throws(IOException::class)
    internal fun connect(address: String, service: UUID): Long = hold(radio.connect(address, service))

    /** Closes a connection that was never opened. One that was opened is closed by its owner. */
    internal fun drop(id: Long) { waiting.remove(id)?.let { close(it) } }

    private fun hold(socket: BluetoothSocket): Long {
        val id = lastId.incrementAndGet()
        waiting[id] = socket
        scope.launch { delay(UNCLAIMED_MS); drop(id) }
        return id
    }

    private fun close(socket: BluetoothSocket) { try { socket.close() } catch (_: IOException) { } }

    private companion object {
        const val UNCLAIMED_MS = 30L * 1000L
    }
}
