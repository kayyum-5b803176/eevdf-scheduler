package com.eevdf.kernel.network

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A packet as bytes and back (7.58.0). */
class PayloadCodecTest {

    private val header = PacketHeader(version = 2, packetId = 41, replyTo = 7, hopsAllowed = 16, deadlineMillis = 5000, schema = 3, key = "wake-3101")

    private fun packet(bytes: ByteArray, speaks: Set<Int> = setOf(2)) = PayloadCodec.decode(bytes, speaks) as Decoded.Packet

    @Test
    fun `every field type survives the round trip and so does the header`() {
        val fields = Fields.of("task" to "Tea ☕", "secs" to 300, "ratio" to 0.25, "loud" to true, "big" to 9_000_000_000L).withSchema(3)
        val back = packet(PayloadCodec.encode(header, fields))
        assertEquals(header, back.header)
        assertEquals("Tea ☕", back.fields.string("task"))
        assertEquals(300L, back.fields.long("secs"))
        assertEquals(0.25, back.fields.double("ratio"), 0.0)
        assertEquals(true, back.fields.boolean("loud"))
        assertEquals(9_000_000_000L, back.fields.long("big"))
        assertEquals(3, back.fields.schema)
    }

    @Test
    fun `an empty payload is the envelope plus the header and nothing else`() {
        val bytes = PayloadCodec.encode(header, Fields.EMPTY)
        assertArrayEquals(Envelope.write(2), bytes.copyOfRange(0, Envelope.SIZE))
        assertEquals(Envelope.SIZE + 2 + 8 + 8 + 2 + 8 + 4 + "wake-3101".length + 2, bytes.size)
        assertTrue(packet(bytes).fields.names.isEmpty())
    }

    @Test
    fun `bytes in another bus version are Incompatible and nothing past the envelope is read`() {
        val future = Envelope.write(9) + byteArrayOf(0x7F, 0x7F)
        val result = PayloadCodec.decode(future)
        assertTrue(result is Decoded.Incompatible)
        assertEquals(9, (result as Decoded.Incompatible).version)
        assertFalse("a side that speaks 9 goes on to read it", PayloadCodec.decode(future, setOf(2, 9)) is Decoded.Incompatible)
    }

    @Test
    fun `bad bytes are Invalid with a reason, never an exception`() {
        val good = PayloadCodec.encode(header, Fields.of("task" to "Tea"))
        assertTrue(PayloadCodec.decode(byteArrayOf(1, 2, 3)) is Decoded.Invalid)
        assertTrue(PayloadCodec.decode(good.copyOf(good.size - 2)) is Decoded.Invalid)
        assertTrue(PayloadCodec.decode(good + byteArrayOf(0)) is Decoded.Invalid)
        val unknownType = good.copyOf().also { it[it.size - 1 - "Tea".length - 4] = 9 }
        val result = PayloadCodec.decode(unknownType)
        assertTrue(result.toString(), result is Decoded.Invalid)
        assertTrue((result as Decoded.Invalid).reason.contains("type"))
    }

    @Test
    fun `a packet over the size limit is refused when written and when read`() {
        val huge = Fields.of("blob" to "x".repeat(MAX_PACKET_BYTES))
        val failed = runCatching { PayloadCodec.encode(header, huge) }
        assertTrue(failed.exceptionOrNull() is IllegalArgumentException)
        assertTrue(PayloadCodec.decode(ByteArray(MAX_PACKET_BYTES + 1)) is Decoded.Invalid)
    }

    @Test
    fun `a newer payload with an extra field is read by an old reader, which ignores it`() {
        val newer = Fields.of("task" to "Tea", "volume" to 7).withSchema(2)
        val old = packet(PayloadCodec.encode(header.copy(schema = 2), newer)).fields
        assertEquals("Tea", old.string("task"))
        assertEquals(setOf("volume"), old.unread())
    }

    @Test
    fun `an old payload missing a field is read by a newer reader, which uses its default`() {
        val old = packet(PayloadCodec.encode(header.copy(schema = 1), Fields.of("task" to "Tea").withSchema(1))).fields
        assertEquals("Tea", old.string("task"))
        assertEquals(5L, old.longOr("volume", 5))
        assertFalse(old.names.contains("volume"))
    }

    @Test
    fun `a payload has schema 1 until the sender says otherwise, and the log records it and the size`() = runBlocking<Unit> {
        assertEquals(1, Fields.of("a" to 1).schema)
        assertEquals(4, Fields.of("a" to 1).withSchema(4).schema)
        val log = BusLog()
        val net = CoreRouter(Supervisor(), log)
        val ping = Address("music", "ping")
        net.serve(ping, "ping.kt", EndpointHandler<Fields, Boolean> { true })
        net.port(Node("autoswitch", "H")).call<Fields, Boolean>(ping, Fields.of("task" to "Tea").withSchema(4))
        val p = log.events.value.first().packet!!
        assertEquals(4, p.schema)
        assertTrue(p.encodedBytes > Envelope.SIZE)
    }
}
