package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Plug
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whatever is plugged into `sync.connection` is found by the device's address, and the texts of the page stay as they were with Bluetooth alone. */
class RadiosTest {
    private class Way(val id: String, val net: CoreRouter, var available: Boolean = true, var permitted: Boolean = true, var on: Boolean = true) {
        var starts = 0
        init {
            net.serve(Address(id, "radio.read"), "t.kt", EndpointHandler<Fields, Fields> { _ ->
                Fields.of("available" to available, "permitted" to permitted, "on" to on, "listening" to false, "permission" to "P", "permissionName" to "Nearby devices")
            })
            net.serve(Address(id, "listening.start"), "t.kt", EndpointHandler<Fields, Fields> { _ -> starts++; Fields.EMPTY })
            net.serve(Address(id, "devices.read"), "t.kt", EndpointHandler<Fields, Fields> { _ -> Fields.of("devices" to 1, "address1" to "A:1", "name1" to "Pixel") })
        }
    }
    private val net = CoreRouter(Supervisor(), BusLog())
    private fun radios(vararg ways: String) = Radios(net, ways.map { Plug("sync.connection", it.replaceFirstChar(Char::uppercase), answers = it) }, emptySet())
    private fun peer(address: String) = SyncDevices.Peer(address, "x", null)

    @Test fun `an address says whose it is, and one saved before stays Bluetooth's`() {
        assertEquals("AA:BB", Radios.key("bluetooth", "AA:BB"))
        assertEquals("cable/AA:BB", Radios.key("cable", "AA:BB"))
        assertEquals("bluetooth" to "AA:BB", Radios.ownerOf("AA:BB") to Radios.bare("AA:BB"))
        assertEquals("cable" to "a/b", Radios.ownerOf("cable/a/b") to Radios.bare("cable/a/b"))
    }

    @Test fun `with Bluetooth alone the texts are as before`() = runBlocking {
        val way = Way("bluetooth", net, available = false, permitted = false, on = false)
        val r = radios("bluetooth")
        suspend fun text(): String? { r.look(); return r.problem(emptyList()) }
        assertEquals("This phone has no Bluetooth", text())
        way.available = true
        assertEquals("Allow \"Nearby devices\" for this app (needed once in every Android user)", text())
        assertEquals(listOf("P"), r.missing)
        way.permitted = true
        assertEquals("Bluetooth is switched off", text())
        way.on = true
        assertNull(text())
        assertEquals(listOf("Pixel" to "A:1"), r.paired())
    }

    @Test fun `only the ways of the chosen devices listen, each once`() = runBlocking {
        val blue = Way("bluetooth", net)
        val cable = Way("cable", net)
        val r = radios("bluetooth", "cable")
        r.look()
        val chosen = listOf(peer("cable/7"))
        assertTrue(r.usable(chosen) && r.idle(chosen))
        assertTrue(r.startListening(chosen))
        assertFalse(r.startListening(chosen))
        assertEquals(0 to 1, blue.starts to cable.starts)
        assertTrue(r.listening("cable/7") && !r.listening("A:1") && !r.idle(chosen))
        assertEquals(listOf("Pixel · Bluetooth" to "A:1", "Pixel · Cable" to "cable/A:1"), r.paired())
    }

    @Test fun `a device of a way that is gone is left alone`() = runBlocking {
        val r = radios()
        assertFalse(r.usable(listOf(peer("A:1"))) || r.idle(listOf(peer("A:1"))) || r.listening("A:1"))
        assertEquals("This phone has no connection to other devices", r.problem(emptyList()))
    }
}
