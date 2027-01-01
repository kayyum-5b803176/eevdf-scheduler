package com.eevdf.capabilities.buslog

import com.eevdf.capabilities.designsystem.screens.RowTone
import com.eevdf.kernel.eventbus.BusRecord
import com.eevdf.kernel.eventbus.PacketHop
import com.eevdf.kernel.eventbus.PacketInfo
import com.eevdf.kernel.eventbus.PacketResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficRowTest {

    private fun packet(
        result: PacketResult, reply: String = "true", problemHop: String? = null, local: Boolean = false,
        request: String = "{task=Tea, secs=300}", from: String = "alarm-ringer", to: String = "foreground-service", ms: Long = 12,
    ) = BusRecord(
        id = 1, topicName = "net:$to.claim.start", publisherId = from, payload = "full text", timestampMs = 0,
        packet = PacketInfo(
            packetId = 7, address = "$to.claim.start", endpoint = "claim.start", fromService = from, toService = to,
            fromNode = "$from/x.kt", local = local, result = result, elapsedMillis = ms, request = request, reply = reply,
            hops = listOf(PacketHop("core", "PASSED")), problemHop = problemHop,
        ),
    )

    @Test
    fun `an answered packet reads as title, metric and the fields, with no note`() {
        val row = TrafficRowText.of(packet(PacketResult.OK), null)
        assertEquals("● v2 foreground-service.claim.start", row.title)
        assertEquals("Unicast · Ok · 12 ms · alarm-ringer → foreground-service", row.metric)
        assertEquals("{task=Tea, secs=300}", row.info)
        assertEquals("", row.note)
    }

    @Test
    fun `a packet inside one capability says so`() {
        val row = TrafficRowText.of(packet(PacketResult.OK, local = true, from = "alarm-ringer", to = "alarm-ringer", ms = 3), null)
        assertEquals("Unicast · Ok · 3 ms · inside alarm-ringer", row.metric)
    }

    @Test
    fun `an answer that left fields unread names them`() {
        val row = TrafficRowText.of(packet(PacketResult.OK, reply = "true  (ignored fields: colour, loud)"), null)
        assertEquals("The receiver ignored: colour, loud", row.note)
        assertEquals("● v2 foreground-service.claim.start", row.title)
    }

    @Test
    fun `no answer names the capability and folder where the packet was last seen, never a file`() {
        val row = TrafficRowText.of(packet(PacketResult.NO_ANSWER, "(timed out after 1000 ms)", "multi-device-sync/logic/alarm-sync.kt", to = "multi-device-sync", ms = 1000), null)
        assertEquals("● v2 multi-device-sync.claim.start", row.title)
        assertEquals("Unicast · No answer · 1000 ms · alarm-ringer → multi-device-sync", row.metric)
        assertEquals("Lost at multi-device-sync › logic: entered, never answered", row.note)
    }

    @Test
    fun `an unrecognized request says what the service does answer`() {
        val row = TrafficRowText.of(packet(PacketResult.UNRECOGNIZED, "(unrecognized: 'storage' does not know 'mode-v2'; it answers: mode)", "storage/call-switch/call-switch-switch.kt"), null)
        assertEquals("● v2 foreground-service.claim.start", row.title)
        assertEquals("Unicast · Not recognized · 12 ms · alarm-ringer → foreground-service", row.metric)
        assertEquals("'storage' does not know 'mode-v2'; it answers: mode", row.note)
    }

    @Test
    fun `busy and bad request show their reason`() {
        assertEquals("'storage' is at its limit: 1 running, 0 waiting", TrafficRowText.of(packet(PacketResult.BUSY, "(busy: 'storage' is at its limit: 1 running, 0 waiting)", "storage/manifest.kt"), null).note)
        assertEquals("field 'secs' is missing", TrafficRowText.of(packet(PacketResult.MALFORMED, "(malformed: field 'secs' is missing)", "storage/x/mode"), null).note)
    }

    @Test
    fun `failed, not allowed and unavailable are problems`() {
        val failed = TrafficRowText.of(packet(PacketResult.FAILED, "(failed: boom)", "foreground-service/claims/claims.kt"), null)
        assertEquals("● v2 foreground-service.claim.start", failed.title)
        assertEquals("Failed at foreground-service › claims: boom", failed.note)
        val denied = TrafficRowText.of(packet(PacketResult.DENIED, "(denied by alarm-ringer/manifest.kt: x)", "alarm-ringer/manifest.kt"), null)
        assertEquals("● v2 foreground-service.claim.start", denied.title)
        assertEquals("Not allowed by alarm-ringer", denied.note)
        val unavailable = TrafficRowText.of(packet(PacketResult.UNAVAILABLE, "(unavailable: x)", "foreground-service/manifest.kt"), null)
        assertEquals("foreground-service is quarantined (stopped at foreground-service)", unavailable.note)
        assertEquals("No route at core", TrafficRowText.of(packet(PacketResult.NO_ROUTE, "(no route: x)", "core"), null).note)
    }

    @Test
    fun `a request with no content shows no extra line and a long one is cut`() {
        assertEquals("", TrafficRowText.of(packet(PacketResult.OK, request = "kotlin.Unit"), null).info)
        assertEquals("", TrafficRowText.of(packet(PacketResult.OK, request = "{}"), null).info)
        val long = TrafficRowText.of(packet(PacketResult.OK, request = "x".repeat(300)), null).info
        assertEquals(80, long.length)
        assertEquals('…', long.last())
    }

    @Test
    fun `a bus event keeps its topic, sender, receivers and payload`() {
        val event = BusRecord(2, "app.foreground-changed", "app-foreground", "true", 0)
        val row = TrafficRowText.of(event, 3)
        assertEquals("○ v1 app.foreground-changed", row.title)
        assertEquals("by app-foreground → 3 receivers", row.metric)
        assertEquals("true", row.info)
        assertEquals("by app-foreground → 1 receiver", TrafficRowText.of(event, 1).metric)
        assertEquals("a fine event is blue", RowTone.EVENT, row.tone)
        assertEquals("by app-foreground", TrafficRowText.of(event, null).metric)
        assertEquals("(no payload)", TrafficRowText.of(BusRecord(3, "t", "p", "", 0), null).info)
    }

    @Test
    fun `where turns a hop's file into a capability and folder`() {
        assertEquals("core", TrafficRowText.where("core"))
        assertEquals("a", TrafficRowText.where("a/manifest.kt"))
        assertEquals("a › b", TrafficRowText.where("a/b/b-switch.kt"))
        assertEquals("an unknown hop", TrafficRowText.where(null))
        assertFalse(TrafficRowText.where("a/b/c.kt").contains(".kt"))
    }

    @Test
    fun `every reply has one tone - green worked, orange needs attention, red failed`() {
        val tone = TrafficRowText::toneOf
        assertEquals(RowTone.OK, tone(PacketResult.OK))
        for (r in listOf(PacketResult.BUSY, PacketResult.NO_ANSWER, PacketResult.UNRECOGNIZED, PacketResult.MALFORMED, PacketResult.NO_ROUTE, PacketResult.INCOMPATIBLE)) assertEquals(r.name, RowTone.ATTENTION, tone(r))
        for (r in listOf(PacketResult.DENIED, PacketResult.UNAVAILABLE, PacketResult.FAILED)) assertEquals(r.name, RowTone.PROBLEM, tone(r))
        assertTrue("a packet row has the same circle for every reply", PacketResult.values().all { TrafficRowText.status(it).startsWith("● ") })
    }

    @Test
    fun `a packet that broke its own limit says it never left`() {
        val failed = TrafficRowText.of(packet(PacketResult.FAILED, "(failed: hop limit: the route needs 6 hops and the packet allows 4)"), null)
        assertEquals("Failed before sending: hop limit: the route needs 6 hops and the packet allows 4", failed.note)
        val late = TrafficRowText.of(packet(PacketResult.NO_ANSWER, "(timed out: no time allowed)"), null)
        assertEquals("Timed out before sending: no time allowed", late.note)
    }
}
