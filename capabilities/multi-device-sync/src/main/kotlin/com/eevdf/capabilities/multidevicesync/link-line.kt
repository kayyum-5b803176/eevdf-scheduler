package com.eevdf.capabilities.multidevicesync

import android.util.Log
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node

/** The asking side of the `link/` messages (7.79.5): the coordinator's orders to the Bluetooth links. Answered by `link/link-endpoints.kt`. */
internal class LinkLine(net: CoreRouter) {
    private val port = net.port(Node("multi-device-sync", LogicSwitch.FOLDER, "link-line.kt"))

    /** Listens for the chosen devices and dials them. Does nothing when Bluetooth sync is off or it already listens. */
    suspend fun start() = send(LINK_START, Fields.EMPTY)

    /** Closes every link and stops listening. */
    suspend fun stop() = send(LINK_STOP, Fields.EMPTY)

    /** Something new is in the folder: tell the linked devices. [dial]: the missing ones are tried again too. */
    suspend fun exchange(dial: Boolean = false) = send(EXCHANGE_START, Fields.of("dial" to dial))

    /** An order that did not work is only noted (the bus log has it too): the next look, every few seconds, tries the links again. */
    private suspend fun send(to: Address, fields: Fields) {
        try { port.askLocal(to, fields, LOCAL_SMALL_MS) } catch (e: IllegalStateException) { Log.w("LinkLine", "$to: ${e.message}") }
    }

    private companion object {
        val LINK_START = Address("multi-device-sync", "link", "link.start")
        val LINK_STOP = Address("multi-device-sync", "link", "link.stop")
        val EXCHANGE_START = Address("multi-device-sync", "link", "exchange.start")
    }
}
