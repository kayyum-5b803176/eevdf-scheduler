package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node

/**
 * What the `link/` folder answers on the packet network (7.79.5), and the one report it sends: `exchange.changed`, after every round with
 * another device. Flat [Fields]. Registered by [LinkSwitch]. Every order returns at once; the links work on their own.
 */
internal class LinkEndpoints(
    private val net: CoreRouter,
    private val links: () -> PhoneLinks,
    private val users: () -> UserLinks,
    private val radios: Radios,
    /** A radio went on or off. */
    private val onRadio: () -> Unit,
) {
    private val port = net.port(Node("multi-device-sync", LinkSwitch.FOLDER, FILE))

    fun serve() {
        // {} → {}
        net.serve(LINK_START, FILE, EndpointHandler<Fields, Fields> { _ -> answerOrError { users().start(); links().start(); Fields.EMPTY } })
        // {} → {}
        net.serve(LINK_STOP, FILE, EndpointHandler<Fields, Fields> { _ -> links().stop(); Fields.EMPTY })
        // {dial} → {}: a round with every linked device and the other users of this phone; with `dial` the missing ones are tried again too
        net.serve(EXCHANGE_START, FILE, EndpointHandler<Fields, Fields> { f ->
            val dial = f.booleanOr("dial", false)
            answerOrError { users().changed(); if (dial) links().syncNow() else links().requestRound(); Fields.EMPTY }
        })
        // hears whoever is plugged in: its radio went on or off, or stopped listening
        net.serve(RADIO_CHANGED, FILE, EndpointHandler<Fields, Unit> { f -> radios.heard(f); onRadio() })
        // hears whoever is plugged in, and adb: a device or another user of this phone connected. Any other use has another service.
        net.serve(CONNECTION_CHANGED, FILE, EndpointHandler<Fields, Unit> { f ->
            val id = f.long("id")
            val address = f.string("address")
            when (f.string("service")) {
                RadioLine.SERVICE -> links().arrived(id, Radios.key(f.sender, address))
                UserLine.SERVICE -> address.toIntOrNull()?.let { users().arrived(id, it) }
            }
        })
        net.subscribe(Multicasts.RADIO_CHANGED, RADIO_CHANGED)
        net.subscribe(Multicasts.CONNECTION_CHANGED, CONNECTION_CHANGED)
    }

    /** `confirmed`: the other device proved it has everything of this member. `samePhone`: it was another user of this phone. */
    suspend fun report(r: DeviceExchange.Result, samePhone: Boolean) {
        port.call<Fields, Unit>(EXCHANGE_CHANGED, Fields.of(
            "name" to r.remoteName, "filesSent" to r.filesSent, "filesReceived" to r.filesReceived, "bytesSent" to r.bytesSent,
            "bytesReceived" to r.bytesReceived, "filesDeleted" to r.filesDeleted, "clockOffsetMs" to r.clockOffsetMs, "confirmed" to (r.confirmed != null && !samePhone), "samePhone" to samePhone,
        ), LOCAL_SMALL_MS)
    }

    private companion object {
        const val FILE = "link-endpoints.kt"
        val LINK_START = Address("multi-device-sync", "link", "link.start")
        val LINK_STOP = Address("multi-device-sync", "link", "link.stop")
        val EXCHANGE_START = Address("multi-device-sync", "link", "exchange.start")
        val RADIO_CHANGED = Address("multi-device-sync", "link", "radio.changed")
        val CONNECTION_CHANGED = Address("multi-device-sync", "link", "connection.changed")
        val EXCHANGE_CHANGED = Address("multi-device-sync", "exchange.changed")
    }
}
