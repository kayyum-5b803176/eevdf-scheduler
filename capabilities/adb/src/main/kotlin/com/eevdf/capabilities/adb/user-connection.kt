package com.eevdf.capabilities.adb

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque
import java.util.TreeMap

/** One message of a connection. [number] counts the DATA pieces from 1; on an ACK it is the last one read, on a CLOSE the last one sent. */
internal class Piece(val kind: Kind, val number: Long, val bytes: ByteArray? = null) {
    enum class Kind { DATA, ACK, CLOSE }
}

/**
 * Two byte streams made of small messages (7.85.0), so what runs over Bluetooth can also run between two users of one phone. Pure: it
 * hands its messages to [transmit] and hears the other side's through [heard], in any order.
 *
 * Pieces are put in order by their number and one that comes twice is dropped. At most [WINDOW] pieces are on their way: the writer
 * waits until the reader has really read some, so neither Android nor the other side ever has to hold much. A writer that waits longer
 * than [stallMs] ends the connection; whoever asked for it can make a new one.
 */
internal class UserConnection(
    /** False when the message could not be sent. */
    private val transmit: (Piece) -> Boolean,
    private val onClosed: () -> Unit = {},
    private val stallMs: Long = STALL_MS,
) {
    private val lock = Object()

    // Writing
    private var sent = 0L
    private var acked = 0L

    // Reading
    private val early = TreeMap<Long, ByteArray>()
    private val ready = ArrayDeque<ByteArray>()
    private var arrived = 0L
    private var read = 0L
    /** The other side closed after this many pieces. */
    private var endsAt = Long.MAX_VALUE

    private var closed = false

    fun heard(piece: Piece) {
        synchronized(lock) {
            when (piece.kind) {
                Piece.Kind.DATA -> {
                    val bytes = piece.bytes
                    if (closed || bytes == null || piece.number <= arrived) return
                    early[piece.number] = bytes
                    while (true) { ready.add(early.remove(arrived + 1) ?: break); arrived++ }
                }
                Piece.Kind.ACK -> acked = maxOf(acked, piece.number)
                Piece.Kind.CLOSE -> endsAt = minOf(endsAt, piece.number)
            }
            lock.notifyAll()
        }
    }

    /** Ends both directions. What was flushed before still reaches the other side. May be called twice. */
    fun close() {
        val last = synchronized(lock) {
            if (closed) return
            closed = true
            lock.notifyAll()
            sent
        }
        transmit(Piece(Piece.Kind.CLOSE, last))
        onClosed()
    }

    val input: InputStream = object : InputStream() {
        private var current = ByteArray(0)
        private var pos = 0

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos == current.size) {
                val (bytes, number) = next() ?: return -1
                current = bytes
                pos = 0
                transmit(Piece(Piece.Kind.ACK, number))
            }
            val n = minOf(len, current.size - pos)
            System.arraycopy(current, pos, b, off, n)
            pos += n
            return n
        }

        override fun available(): Int = current.size - pos
        override fun close() = this@UserConnection.close()
    }

    /** The next piece in order; null when the other side closed and everything was read. */
    private fun next(): Pair<ByteArray, Long>? = synchronized(lock) {
        while (ready.isEmpty()) {
            if (closed) throw IOException("the connection was closed")
            if (read >= endsAt) return null
            lock.wait()
        }
        read++
        ready.poll()!! to read
    }

    val output: OutputStream = object : OutputStream() {
        private val buffer = ByteArray(PIECE)
        private var used = 0

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            while (from < off + len) {
                val n = minOf(off + len - from, buffer.size - used)
                System.arraycopy(b, from, buffer, used, n)
                used += n
                from += n
                if (used == buffer.size) flush()
            }
        }

        override fun flush() {
            if (used == 0) return
            val number = place()
            val bytes = buffer.copyOf(used)
            used = 0
            if (!transmit(Piece(Piece.Kind.DATA, number, bytes))) { this@UserConnection.close(); throw IOException("Android did not send it") }
        }

        override fun close() { try { flush() } finally { this@UserConnection.close() } }
    }

    /** Waits until fewer than [WINDOW] pieces are on their way; the number of the next one. */
    private fun place(): Long {
        val until = System.nanoTime() + stallMs * 1_000_000
        synchronized(lock) {
            while (true) {
                if (closed || endsAt != Long.MAX_VALUE) throw IOException("the connection was closed")
                if (sent - acked < WINDOW) return ++sent
                val left = (until - System.nanoTime()) / 1_000_000
                if (left <= 0) break
                lock.wait(left)
            }
        }
        close()
        throw IOException("the other user does not read any more")
    }

    companion object {
        /** Well under what Android allows in one message (about 1 MB, shared with everything else under way). */
        const val PIECE = 64 * 1024
        const val WINDOW = 4
        const val STALL_MS = 20_000L
    }
}
