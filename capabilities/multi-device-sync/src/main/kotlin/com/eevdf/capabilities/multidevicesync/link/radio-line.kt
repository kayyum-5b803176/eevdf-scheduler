package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import java.io.IOException

/** Bluetooth as last heard: is there any, may the app use it, is it on, and does it wait for the other devices? */
internal data class RadioState(val available: Boolean = false, val permitted: Boolean = false, val on: Boolean = false, val listening: Boolean = false)

/**
 * The asking side of the `bluetooth` capability's messages (7.80.0). [state] is remembered: `radio.read` is asked when the app opens and when a
 * permission may have changed, and between those `radio/changed` reports every change, so a look at it costs nothing.
 */
internal class RadioLine(net: CoreRouter) {
    private val port = net.port(Node("multi-device-sync", LinkSwitch.FOLDER, "radio-line.kt"))

    @Volatile var state = RadioState()
        private set

    /** Asks again; what was last heard stays when there is no answer. */
    suspend fun look() { try { heard(port.askLocal(RADIO_READ, Fields.EMPTY, SHORT_MS)) } catch (_: IllegalStateException) { } }

    private var lastReport = 0L

    /** An answer or a report. Reports are numbered; one that comes after a later one is dropped. */
    @Synchronized fun heard(f: Fields) {
        val number = f.sequence
        if (number != null) { if (number <= lastReport) return; lastReport = number }
        state = RadioState(f.boolean("available"), f.boolean("permitted"), f.boolean("on"), f.boolean("listening"))
    }

    /** Paired devices as (name, address). */
    suspend fun paired(): List<Pair<String, String>> = try {
        val f = port.askLocal(DEVICES_READ, Fields.EMPTY, SHORT_MS)
        (1..f.long("devices").toInt()).map { f.string("name$it") to f.string("address$it") }
    } catch (_: IllegalStateException) { emptyList() }

    /** False when it could not start: Bluetooth went off, or the permission is missing. */
    suspend fun startListening(): Boolean {
        val works = try { port.askLocal(LISTENING_START, Fields.of("name" to SERVICE_NAME, "service" to SERVICE), SHORT_MS); true } catch (_: IllegalStateException) { false }
        state = state.copy(listening = works)
        return works
    }

    suspend fun stopListening() {
        try { port.askLocal(LISTENING_STOP, Fields.EMPTY, SHORT_MS) } catch (_: IllegalStateException) { }
        state = state.copy(listening = false)
    }

    /** The number of a new connection to [address]. Throws when the device does not answer; that takes up to 12 seconds. */
    @Throws(IOException::class)
    suspend fun connect(address: String): Long =
        try { port.askLocal(CONNECTION_START, Fields.of("address" to address, "service" to SERVICE), CONNECT_MS).long("id") } catch (e: IllegalStateException) { throw IOException(e.message, e) }

    /** Closes a connection that is not wanted. */
    suspend fun drop(id: Long) { try { port.askLocal(CONNECTION_STOP, Fields.of("id" to id), SHORT_MS) } catch (_: IllegalStateException) { } }

    companion object {
        private const val SERVICE_NAME = "Scheduler sync"
        /** Fixed for this app; both phones must use the same one. */
        const val SERVICE = "6f3c2a1e-9b84-4c55-8a0e-5e1b2d7e0e5d"
        private const val SHORT_MS = 10L * 1000L
        private const val CONNECT_MS = 60L * 1000L
        private val RADIO_READ = Address("bluetooth", "radio.read")
        private val DEVICES_READ = Address("bluetooth", "devices.read")
        private val LISTENING_START = Address("bluetooth", "listening.start")
        private val LISTENING_STOP = Address("bluetooth", "listening.stop")
        private val CONNECTION_START = Address("bluetooth", "connection.start")
        private val CONNECTION_STOP = Address("bluetooth", "connection.stop")
    }
}
