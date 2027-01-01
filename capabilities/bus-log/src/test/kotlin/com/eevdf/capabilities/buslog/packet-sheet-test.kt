package com.eevdf.capabilities.buslog

import com.eevdf.capabilities.buslog.PacketSheet.Part
import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.PacketHop
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketSheetTest {

    private fun record(
        result: PacketResult = PacketResult.OK, local: Boolean = false, reply: String = "true", request: String = "{task=Tea}",
        hops: List<PacketHop> = emptyList(), problemHop: String? = null, to: String = "multi-device-sync",
    ) = BusRecord(
        1, "net:$to.ring.check", "alarm-ringer", "full", 0,
        PacketInfo(9, "$to.ring.check", "ring.check", "alarm-ringer", to, "alarm-ringer/ring/alarm-expiry.kt", local, result, 1000, request, reply, hops, problemHop, toFolder = "logic"),
    )

    private fun lines(parts: List<Part>) = parts.filterIsInstance<Part.Line>().map { it.label to it.value }
    private fun notes(parts: List<Part>) = parts.filterIsInstance<Part.Note>().map { it.text }

    /** [at] is in microseconds, as the kernel records it. */
    private fun hop(name: String, state: String, at: Long, held: Long = -1) = PacketHop(name, state, "", at, held)

    private fun route(parts: List<Part>) = lines(parts).filter { it.first.firstOrNull()?.isDigit() == true }

    @Test
    fun `an answered packet is a numbered traceroute with one name per hop and a time`() {
        val hops = listOf(
            hop("alarm-ringer/ring/ring-switch.kt", "PASSED", 40), hop("alarm-ringer/manifest.kt", "PASSED", 90), hop("core", "PASSED", 150),
            hop("multi-device-sync/manifest.kt", "PASSED", 210), hop("multi-device-sync/logic/logic-switch.kt", "PASSED", 260),
            PacketHop("multi-device-sync/logic/should-ring.kt", "PASSED", "NODE", 330, 41_000),
        )
        val parts = PacketSheet.parts(record(hops = hops), null, "13:39:57.120")
        assertEquals("multi-device-sync.ring.check", (parts.first() as Part.Title).text)
        assertEquals(
            listOf(
                "1  node  alarm-expiry.kt" to "0.00 ms", "2  switch  ring" to "0.04 ms", "3  router  alarm-ringer" to "0.09 ms", "4  core  core" to "0.15 ms",
                "5  router  multi-device-sync" to "0.21 ms", "6  switch  logic" to "0.26 ms", "7  node  should-ring.kt" to "0.33 ms · ran 41 ms",
            ),
            route(parts),
        )
        assertTrue(notes(parts).contains("7 hops · 1000 ms"))
        assertTrue(parts.filterIsInstance<Part.Label>().any { it.text == "Route to multi-device-sync.ring.check" })
    }

    @Test
    fun `a packet that got no answer ends in stars at the node that held it`() {
        val hops = listOf(
            hop("alarm-ringer/ring/ring-switch.kt", "PASSED", 40), hop("alarm-ringer/manifest.kt", "PASSED", 90), hop("core", "PASSED", 150),
            hop("multi-device-sync/manifest.kt", "PASSED", 210), hop("multi-device-sync/logic/logic-switch.kt", "PASSED", 260),
            PacketHop("multi-device-sync/logic/should-ring.kt", "ENTERED", "NODE", 330),
        )
        val parts = PacketSheet.parts(record(PacketResult.NO_ANSWER, reply = "(timed out after 1000 ms)", hops = hops, problemHop = "multi-device-sync/logic/should-ring.kt"), null, "t")
        assertEquals("7  node  should-ring.kt" to "* * *", route(parts).last())
        assertTrue(notes(parts).contains("stopped at hop 7 · 1000 ms"))
        assertTrue(notes(parts).contains("● No answer"))
        assertTrue(notes(parts).contains("None. The packet reached should-ring.kt and never came back."))
    }

    @Test
    fun `a packet refused at the core shows the hops it never reached`() {
        val hops = listOf(hop("storage/call-switch/call-switch-switch.kt", "PASSED", 40), hop("storage/manifest.kt", "PASSED", 90), hop("core", "STOPPED", 150))
        val parts = PacketSheet.parts(
            record(PacketResult.DENIED, reply = "(denied by core: storage may not call it)", hops = hops, problemHop = "core", to = "alarm-ringer")
                .let { r -> BusRecord(r.id, r.topicName.replace("alarm-ringer.ring.check", "alarm-ringer.saved-timer.plan"), r.publisherId, r.payload, r.timestampMs, r.packet!!.copy(address = "alarm-ringer.saved-timer.plan", endpoint = "saved-timer.plan", toFolder = "schedule", fromService = "storage", fromNode = "storage/call-switch/call-it.kt", local = false)) },
            null, "t",
        )
        assertEquals(
            listOf(
                "1  node  call-it.kt" to "0.00 ms", "2  switch  call-switch" to "0.04 ms", "3  router  storage" to "0.09 ms", "4  core  core" to "0.15 ms  ● denied",
                "5  router  alarm-ringer" to "not reached", "6  switch  schedule" to "not reached", "7  node  saved-timer.plan" to "not reached",
            ),
            route(parts),
        )
        assertTrue(notes(parts).contains("stopped at hop 4 · 1000 ms"))
    }

    @Test
    fun `a packet that stopped at a switch because nobody knows the request`() {
        val hops = listOf(hop("storage/call-switch/call-switch-switch.kt", "PASSED", 40), hop("storage/manifest.kt", "PASSED", 90), hop("core", "PASSED", 150), hop("calc/manifest.kt", "PASSED", 210), hop("calc/ops/ops-switch.kt", "STOPPED", 1_200))
        val parts = PacketSheet.parts(
            record(PacketResult.UNRECOGNIZED, reply = "(unrecognized: 'calc' does not know 'x'; it answers: add)", hops = hops, problemHop = "calc/ops/ops-switch.kt")
                .let { r -> BusRecord(r.id, r.topicName, r.publisherId, r.payload, r.timestampMs, r.packet!!.copy(address = "calc.x", endpoint = "x", toFolder = "ops", fromService = "storage", toService = "calc", fromNode = "storage/call-switch/call-it.kt")) },
            null, "t",
        )
        assertTrue(route(parts).contains("7  node  x" to "not reached"))
        assertTrue(route(parts).contains("6  switch  ops" to "1.20 ms  ● not recognized"))
        val stopped = parts.filterIsInstance<PacketSheet.Part.Line>().first { it.label == "6  switch  ops" }
        assertEquals("the hop where it stopped is coloured, orange for a reply that needs attention", com.eevdf.capabilities.designsystem.screens.RowTone.ATTENTION, stopped.tone)
        assertTrue(notes(parts).contains("'calc' does not know 'x'; it answers: add"))
    }

    @Test
    fun `a packet inside one capability is four short lines and says it never left`() {
        val hops = listOf(hop("alarm-ringer/ring/ring-switch.kt", "PASSED", 30), hop("alarm-ringer/screen/screen-switch.kt", "PASSED", 60), PacketHop("alarm-ringer/screen/show-timer.kt", "PASSED", "NODE", 100, 15_000))
        val parts = PacketSheet.parts(
            record(local = true, to = "alarm-ringer", hops = hops).let { r -> BusRecord(r.id, r.topicName, r.publisherId, r.payload, r.timestampMs, r.packet!!.copy(address = "alarm-ringer.timer.show", endpoint = "show-timer", toFolder = "screen")) },
            null, "t",
        )
        assertEquals(listOf("1  node  alarm-expiry.kt", "2  switch  ring", "3  switch  screen", "4  node  show-timer.kt"), route(parts).map { it.first })
        assertEquals("4  node  show-timer.kt" to "0.10 ms · ran 15 ms", route(parts).last())
        assertTrue(lines(parts).contains("Kind" to "unicast, inside one capability"))
        assertTrue(notes(parts).contains("Stayed inside alarm-ringer: no router, no core and no quarantine check."))
    }

    @Test
    fun `a hop with no recorded time shows a dash`() {
        val parts = PacketSheet.parts(record(hops = listOf(PacketHop("core", "PASSED"))), null, "t")
        assertTrue(route(parts).any { it.first.endsWith("core  core") && it.second == "—" })
    }

    @Test
    fun `an answered packet shows its answer, the fields it ignored, and nothing for a request with no content`() {
        val parts = PacketSheet.parts(record(reply = "true  (ignored fields: colour)", request = "kotlin.Unit"), null, "t")
        assertTrue(notes(parts).contains("true"))
        assertTrue(notes(parts).contains("The receiver ignored: colour"))
        assertTrue(notes(parts).contains("Nothing"))
        assertTrue(notes(PacketSheet.parts(record(reply = "kotlin.Unit"), null, "t")).contains("Done (no value)"))
    }

    @Test
    fun `a bus event gets a short sheet with its sender, receivers and payload`() {
        val event = BusRecord(2, "app.foreground-changed", "app-foreground", "true", 0)
        val parts = PacketSheet.parts(event, 3, "t")
        assertEquals("app.foreground-changed", (parts.first() as Part.Title).text)
        assertEquals(listOf("Sent by" to "app-foreground", "Receivers" to "3"), lines(parts))
        assertTrue(notes(parts).contains("true"))
        assertFalse(lines(PacketSheet.parts(event, null, "t")).any { it.first == "Receivers" })
        assertTrue(notes(PacketSheet.parts(BusRecord(3, "t", "p", "", 0), null, "t")).contains("(no payload)"))
    }

    @Test
    fun `a group send with a stopped member names it above the payload`() {
        val event = BusRecord(4, "net:group.g", "a", "← handled by 0 of 1\n  ✗ a/x  STOPPED", 0)
        assertTrue(notes(PacketSheet.parts(event, null, "t")).contains("Stopped at a/x"))
    }
    @Test
    fun `the sheet shows the header the packet carried, and an Incompatible packet says who speaks what`() {
        val info = record(result = PacketResult.INCOMPATIBLE, reply = "(incompatible bus: the packet is v2; core speaks v3, v4)", hops = listOf(hop("core", "STOPPED", 150))).packet!!
            .copy(busVersion = 2, hopsAllowed = 16, deadlineMillis = 5000, peerSpeaks = listOf(3, 4))
        val parts = PacketSheet.parts(BusRecord(1, "net:x.y", "a", "full", 0, info), null, "t")
        assertTrue(lines(parts).containsAll(listOf("Bus version" to "v2", "Schema" to "1", "Packet" to "#9", "Hops allowed" to "16", "Time allowed" to "5000 ms")))
        assertEquals("● Incompatible", TrafficRowText.status(PacketResult.INCOMPATIBLE))
        assertTrue(notes(parts).contains("Peer speaks v3, v4; this packet is v2. Nothing was delivered."))
    }

    @Test
    fun `a row recorded without a header has no Header line`() {
        assertFalse(lines(PacketSheet.parts(record(), null, "t")).any { it.first == "Bus version" || it.first == "Size" })
    }

    @Test
    fun `the sheet shows the schema and how many bytes the packet would weigh`() {
        val info = record().packet!!.copy(busVersion = 2, hopsAllowed = 16, deadlineMillis = 5000, schema = 3, encodedBytes = 38)
        val parts = PacketSheet.parts(BusRecord(1, "net:x.y", "a", "full", 0, info), null, "t")
        assertTrue(lines(parts).contains("Schema" to "3"))
        assertTrue(lines(parts).contains("Size" to "38 bytes encoded"))
        val typed = record().packet!!.copy(busVersion = 2, hopsAllowed = 16, deadlineMillis = 5000)
        assertTrue("a typed payload says so", lines(PacketSheet.parts(BusRecord(1, "net:x.y", "a", "full", 0, typed), null, "t")).contains("Size" to "typed object, can't leave this app yet"))
        assertEquals("no payload", PacketSheet.size(typed.copy(request = "Unit")))
        assertEquals("no payload", PacketSheet.size(typed.copy(request = "kotlin.Unit")))
        assertEquals("38 bytes encoded", PacketSheet.size(typed.copy(encodedBytes = 38, request = "{task=Tea}")))
        assertTrue("every header row is short enough to keep its label", PacketSheet.header(typed).all { it.second.length <= 12 })
    }

    @Test
    fun `a repeated call shows its key and which packet it was answered from`() {
        val info = record().packet!!.copy(busVersion = 2, hopsAllowed = 16, deadlineMillis = 5000, key = "wake-1", repeatOf = 41)
        val parts = PacketSheet.parts(BusRecord(1, "net:x.y", "a", "full", 0, info), null, "t")
        assertTrue(lines(parts).contains("Key" to "wake-1"))
        assertTrue(lines(parts).contains("Repeat" to "answered from memory (packet #41)"))
        assertTrue(TrafficRowText.of(BusRecord(1, "net:x.y", "a", "full", 0, info), null).metric.startsWith("Unicast · Ok · repeat · "))
        assertFalse(lines(PacketSheet.parts(record(), null, "t")).any { it.first == "Key" || it.first == "Repeat" })
    }

    @Test
    fun `a retried call shows which attempt it was, and a call that never retries shows none`() {
        val info = record().packet!!.copy(busVersion = 2, hopsAllowed = 16, deadlineMillis = 5000, attempt = 2, attempts = 3)
        val parts = PacketSheet.parts(BusRecord(1, "net:x.y", "a", "full", 0, info), null, "t")
        assertTrue(lines(parts).contains("Attempt" to "2 of 3"))
        assertTrue(TrafficRowText.of(BusRecord(1, "net:x.y", "a", "full", 0, info), null).metric.startsWith("Unicast · Ok · retry 2 · "))
        assertFalse(lines(PacketSheet.parts(record(), null, "t")).any { it.first == "Attempt" })
        assertFalse(TrafficRowText.of(record(), null).metric.contains("retry"))
    }
}
