package com.eevdf.capabilities.bluetooth

import android.Manifest
import android.provider.Settings
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import java.io.IOException
import java.util.UUID

/**
 * What this capability answers and reports on the packet network. Flat [Fields] both ways. `service` is the id both devices must use to
 * find each other, so two uses of Bluetooth never meet. A device that is away, or a radio that is off, is an ordinary answer with an
 * `error` in it, not an exception: it is no fault of this capability.
 */
internal class BluetoothEndpoints(
    private val net: CoreRouter,
    private val radio: BluetoothRadio,
    private val connections: BluetoothConnections,
) {
    private val port = net.port(Node("bluetooth", FILE))

    fun serve() {
        // {} → {available, permitted, on, listening, permission, permissionName, settings}: the last three are for whoever asks the person
        net.serve(RADIO_READ, FILE, EndpointHandler<Fields, Fields> { _ -> state() })
        // {} → {devices, address1, name1 …}
        net.serve(DEVICES_READ, FILE, EndpointHandler<Fields, Fields> { _ ->
            val paired = radio.pairedDevices()
            val list = paired.flatMapIndexed { i, (name, address) -> listOf("address${i + 1}" to address, "name${i + 1}" to name) }
            Fields.of("devices" to paired.size, *list.toTypedArray())
        })
        // {name, service} → {}
        net.serve(LISTENING_START, FILE, EndpointHandler<Fields, Fields> { f ->
            val name = f.string("name")
            val service = f.string("service")
            orError { connections.startListening(name, UUID.fromString(service)); Fields.EMPTY }
        })
        // {} → {}
        net.serve(LISTENING_STOP, FILE, EndpointHandler<Fields, Fields> { _ -> connections.stopListening(); Fields.EMPTY })
        // {address, service} → {id}; takes up to 12 seconds
        net.serve(CONNECTION_START, FILE, EndpointHandler<Fields, Fields> { f ->
            val address = f.string("address")
            val service = f.string("service")
            orError { Fields.of("id" to connections.connect(address, UUID.fromString(service))) }
        })
        // {id} → {}
        net.serve(CONNECTION_STOP, FILE, EndpointHandler<Fields, Fields> { f -> connections.drop(f.long("id")); Fields.EMPTY })
    }

    /** The radio went on or off, or the listening ended. One at a time, so a later report never carries an older state. */
    @Synchronized fun reportRadio() { port.multicast(Multicasts.RADIO_CHANGED, state()) }

    /** A device connected; connection [id] waits to be opened. */
    fun reportConnection(id: Long, address: String, service: UUID) {
        port.multicast(Multicasts.CONNECTION_CHANGED, Fields.of("id" to id, "address" to address, "service" to "$service"))
    }

    private fun state() = Fields.of(
        "available" to radio.isAvailable, "permitted" to radio.hasPermission(), "on" to radio.isOn(), "listening" to connections.isListening,
        "permission" to Manifest.permission.BLUETOOTH_CONNECT, "permissionName" to "Nearby devices", "settings" to Settings.ACTION_BLUETOOTH_SETTINGS,
    )

    private fun orError(work: () -> Fields): Fields = try {
        work()
    } catch (e: IOException) {
        Fields.of("error" to (e.message ?: "Bluetooth did not answer"))
    } catch (e: IllegalArgumentException) {
        Fields.of("error" to (e.message ?: "not a valid service id"))
    }

    private companion object {
        const val FILE = "bluetooth-endpoints.kt"
        val RADIO_READ = Address("bluetooth", "radio.read")
        val DEVICES_READ = Address("bluetooth", "devices.read")
        val LISTENING_START = Address("bluetooth", "listening.start")
        val LISTENING_STOP = Address("bluetooth", "listening.stop")
        val CONNECTION_START = Address("bluetooth", "connection.start")
        val CONNECTION_STOP = Address("bluetooth", "connection.stop")
    }
}
