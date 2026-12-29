package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import java.io.IOException

/**
 * A way to other devices as last heard: is there any, may the app use it, is it on, and does it wait for the other devices? [permission] is
 * what Android has to be asked for, [permissionName] its name for the person, [settings] the page of Android's settings where devices are paired; empty when there is none.
 */
internal data class RadioState(
    val available: Boolean = false, val permitted: Boolean = false, val on: Boolean = false, val listening: Boolean = false,
    val permission: String = "", val permissionName: String = "", val settings: String = "",
) {
    val usable: Boolean get() = available && permitted && on
}

/**
 * The asking side of one capability that is plugged into `sync.connection` (7.80.0; any of them since 7.91.0): [owner] is its id, [label] its name
 * for the person. [state] is remembered: `radio.read` is asked when the app opens and when a permission may have changed, and between those
 * `radio.changed` reports every change, so a look at it costs nothing.
 */
internal class RadioLine(net: CoreRouter, val owner: String, val label: String) {
    private val port = net.port(Node("multi-device-sync", LinkSwitch.FOLDER, "radio-line.kt"))

    @Volatile var state = RadioState()
        private set

    /** Asks again; what was last heard stays when there is no answer. */
    suspend fun look() { try { heard(port.askLocal(radioRead, Fields.EMPTY, SHORT_MS)) } catch (_: IllegalStateException) { } }

    private var lastReport = 0L

    /** An answer or a report. Reports are numbered; one that comes after a later one is dropped. */
    @Synchronized fun heard(f: Fields) {
        val number = f.sequence
        if (number != null) { if (number <= lastReport) return; lastReport = number }
        state = RadioState(
            f.boolean("available"), f.boolean("permitted"), f.boolean("on"), f.boolean("listening"),
            f.stringOr("permission", ""), f.stringOr("permissionName", ""), f.stringOr("settings", ""),
        )
    }

    /** The devices it can reach, as (name, address). */
    suspend fun paired(): List<Pair<String, String>> = try {
        val f = port.askLocal(devicesRead, Fields.EMPTY, SHORT_MS)
        (1..f.long("devices").toInt()).map { f.string("name$it") to f.string("address$it") }
    } catch (_: IllegalStateException) { emptyList() }

    /** False when it could not start: the radio went off, or the permission is missing. */
    suspend fun startListening(): Boolean {
        val works = try { port.askLocal(listeningStart, Fields.of("name" to SERVICE_NAME, "service" to SERVICE), SHORT_MS); true } catch (_: IllegalStateException) { false }
        state = state.copy(listening = works)
        return works
    }

    suspend fun stopListening() {
        try { port.askLocal(listeningStop, Fields.EMPTY, SHORT_MS) } catch (_: IllegalStateException) { }
        state = state.copy(listening = false)
    }

    /** The number of a new connection to [address]. Throws when the device does not answer; that takes up to 12 seconds. */
    @Throws(IOException::class)
    suspend fun connect(address: String): Long =
        try { port.askLocal(connectionStart, Fields.of("address" to address, "service" to SERVICE), CONNECT_MS).long("id") } catch (e: IllegalStateException) { throw IOException(e.message, e) }

    /** Closes a connection that is not wanted. */
    suspend fun drop(id: Long) { try { port.askLocal(connectionStop, Fields.of("id" to id), SHORT_MS) } catch (_: IllegalStateException) { } }

    private val radioRead = Address(owner, "radio.read")
    private val devicesRead = Address(owner, "devices.read")
    private val listeningStart = Address(owner, "listening.start")
    private val listeningStop = Address(owner, "listening.stop")
    private val connectionStart = Address(owner, "connection.start")
    private val connectionStop = Address(owner, "connection.stop")

    companion object {
        private const val SERVICE_NAME = "Scheduler sync"
        /** Fixed for this app; both devices must use the same one. */
        const val SERVICE = "6f3c2a1e-9b84-4c55-8a0e-5e1b2d7e0e5d"
        private const val SHORT_MS = 10L * 1000L
        private const val CONNECT_MS = 60L * 1000L
    }
}
