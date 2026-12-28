package com.eevdf.capabilities.adb

import java.io.DataInputStream
import java.io.IOException
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserConnectionTest {

    /** Two ends; every message arrives a little later, some of them twice and out of order. */
    private class Pair2(lost: (Piece) -> Boolean = { false }, stallMs: Long = 20_000L) {
        private val post = Executors.newScheduledThreadPool(4) { r -> Thread(r).apply { isDaemon = true } }
        private val random = Random(7)
        var mostUnderWay = 0
        private var underWay = 0
        lateinit var a: UserConnection
        lateinit var b: UserConnection
        private fun carry(piece: Piece, to: () -> UserConnection, lost: (Piece) -> Boolean): Boolean {
            if (lost(piece)) return true
            if (piece.kind == Piece.Kind.DATA) synchronized(this) { underWay++; mostUnderWay = maxOf(mostUnderWay, underWay) }
            repeat(if (random.nextInt(5) == 0) 2 else 1) { n ->
                post.schedule({ if (n == 0 && piece.kind == Piece.Kind.DATA) synchronized(this) { underWay-- }; to().heard(piece) }, random.nextInt(8).toLong(), TimeUnit.MILLISECONDS)
            }
            return true
        }
        init {
            a = UserConnection({ carry(it, { b }, lost) }, stallMs = stallMs)
            b = UserConnection({ carry(it, { a }, lost) }, stallMs = stallMs)
        }
    }

    @Test(timeout = 30_000) fun `bytes arrive whole and in order, both ways at once`() {
        val pair = Pair2()
        val one = ByteArray(3_000_001).also { Random(1).nextBytes(it) }
        val two = ByteArray(1_234_567).also { Random(2).nextBytes(it) }
        val writers = listOf(Thread { pair.a.output.write(one); pair.a.output.flush() }, Thread { pair.b.output.write(two); pair.b.output.flush() })
        writers.forEach { it.start() }
        val got = ByteArray(two.size)
        val reader = Thread { DataInputStream(pair.a.input).readFully(got) }.apply { start() }
        val other = ByteArray(one.size).also { DataInputStream(pair.b.input).readFully(it) }
        (writers + reader).forEach { it.join() }
        assertArrayEquals(one, other)
        assertArrayEquals(two, got)
        assertTrue("${pair.mostUnderWay}", pair.mostUnderWay <= 2 * UserConnection.WINDOW)
    }

    @Test(timeout = 10_000) fun `what was sent before closing is still read, then the stream ends`() {
        val pair = Pair2()
        pair.a.output.write(ByteArray(100_000) { 5 })
        pair.a.output.close()
        assertEquals(100_000, pair.b.input.readBytes().size)
        assertEquals(-1, pair.b.input.read())
    }

    @Test(timeout = 10_000) fun `a writer nobody reads from gives up`() {
        val pair = Pair2(stallMs = 200)
        val error = runCatching { pair.a.output.write(ByteArray(UserConnection.PIECE * (UserConnection.WINDOW + 1))) }.exceptionOrNull()
        assertTrue("$error", error is IOException)
    }

    @Test(timeout = 10_000) fun `closing wakes a reader that waits`() {
        val pair = Pair2()
        var error: Throwable? = null
        val reader = Thread { error = runCatching { pair.a.input.read() }.exceptionOrNull() }.apply { start() }
        Thread.sleep(100)
        pair.a.close()
        reader.join()
        assertTrue("$error", error is IOException)
    }
}
