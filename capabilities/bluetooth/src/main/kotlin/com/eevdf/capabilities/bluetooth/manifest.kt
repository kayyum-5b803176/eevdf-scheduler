package com.eevdf.capabilities.bluetooth

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Plug

/**
 * The ONLY capability that touches Android's Bluetooth (7.80.0; the radio was a file of `multi-device-sync` before). It makes and holds
 * connections to paired devices and knows nothing about what goes through them: no tasks, no sync, no files.
 *
 * Everything is asked over bus v2 with plain values, and what happens by itself is reported as a multicast: the radio went on or off
 * ([Multicasts.RADIO_CHANGED]), a device connected ([Multicasts.CONNECTION_CHANGED]).
 *
 * One thing cannot be a bus message: the bytes of a connection, which are a stream. The one who asked opens connection number `id` through the
 * kernel's `ConnectionSource`. The sync finds this capability in its slot `sync.connection` (7.91.0); neither names the other.
 */
object BluetoothManifest : CapabilityManifest {
    override val capabilityId = "bluetooth"
    override val shortName = "bluetooth"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    override val serves: Set<Address> = setOf(
        Address("bluetooth", "radio.read"),         // is there Bluetooth, is it allowed, on, and does it listen?
        Address("bluetooth", "devices.read"),       // the devices paired in Android's settings
        Address("bluetooth", "listening.start"),    // wait for a paired device to connect
        Address("bluetooth", "listening.stop"),   // stop waiting
        Address("bluetooth", "connection.start"),   // connect to one device
        Address("bluetooth", "connection.stop"),    // close a connection nobody wants
    )
    override val plugs: List<Plug> = listOf(Plug("sync.connection", "Bluetooth", answers = "bluetooth"))

    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.RADIO_CHANGED, Multicasts.CONNECTION_CHANGED)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: no new connection is made. The sync keeps writing to the shared folder and tries again later.
    }
}
