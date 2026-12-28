package com.eevdf.capabilities.adb

import android.content.Context
import android.content.Intent
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The connections to other users of this phone (7.85.0), and the messages they are made of. One object for the process, as
 * [UserMessages] is. Each use has its own service name, so two uses never meet. What another user opens for a service is held by its
 * number and handed to [arrived]; one that nobody takes within [UNCLAIMED_MS] is closed. The speed test of the test card answers itself.
 */
internal object UserConnections {
    private const val OPEN = "open"
    private const val OPENED = "opened"
    private const val PIECE = "piece"

    private const val PIECE_KIND = "piece-kind"
    private const val PIECE_NUMBER = "piece-number"
    private const val BYTES = "bytes"
    /** The user that opened the connection. With its number this names a connection the same way on both sides. */
    private const val OPENER = "opener"
    private const val SERVICE = "service"
    private const val TEST = "test"

    private const val OPEN_MS = 10_000L
    private const val UNCLAIMED_MS = 30_000L
    private const val TEST_MS = 30_000L
    private const val TEST_BYTES = 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connections = ConcurrentHashMap<String, UserConnection>()
    private val opening = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val waiting = ConcurrentHashMap<Long, UserConnection>()
    private val lastId = AtomicLong(0)

    /** Hears of a connection that another user opened: its number, the user, the service. */
    @Volatile var arrived: (id: Long, user: Int, service: String) -> Unit = { id, _, _ -> drop(id) }

    /** Opens a connection to [user]; its number, or null when that user does not answer. */
    suspend fun start(context: Context, user: Int, service: String): Long? = connect(context, user, service)?.let { hold(it) }

    /** Connection [id], once: the caller owns it from now on and closes it. */
    fun open(id: Long): UserConnection? = waiting.remove(id)

    /** Closes a connection that nobody took. */
    fun drop(id: Long) { waiting.remove(id)?.close() }

    private fun hold(connection: UserConnection): Long {
        val id = lastId.incrementAndGet()
        waiting[id] = connection
        scope.launch { delay(UNCLAIMED_MS); drop(id) }
        return id
    }

    /** Null when the other user does not answer. */
    private suspend fun connect(context: Context, user: Int, service: String): UserConnection? {
        val number = UserMessages.nextNumber()
        val key = key(UserMessages.me, number)
        val answered = CompletableDeferred<Unit>()
        opening[key] = answered
        val connection = make(context, user, UserMessages.me, number)
        val open = UserMessages.send(context, user, OPEN, number) { putExtra(SERVICE, service) } && withTimeoutOrNull(OPEN_MS) { answered.await() } != null
        opening.remove(key)
        return if (open) connection else { connection.close(); null }
    }

    /** True when [message] belonged to a connection. */
    fun received(context: Context, from: Int, kind: String?, number: Long, message: Intent): Boolean {
        when (kind) {
            OPEN -> {
                val connection = make(context, from, from, number)
                UserMessages.send(context, from, OPENED, number)
                val service = message.getStringExtra(SERVICE).orEmpty()
                if (service == TEST) scope.launch { answerTest(connection) } else arrived(hold(connection), from, service)
            }
            OPENED -> opening[key(UserMessages.me, number)]?.complete(Unit)
            PIECE -> {
                val pieceKind = Piece.Kind.values().getOrNull(message.getIntExtra(PIECE_KIND, -1)) ?: return true
                val piece = Piece(pieceKind, message.getLongExtra(PIECE_NUMBER, 0L), message.getByteArrayExtra(BYTES))
                connections[key(message.getIntExtra(OPENER, from), number)]?.heard(piece)
            }
            else -> return false
        }
        return true
    }

    private fun make(context: Context, user: Int, opener: Int, number: Long): UserConnection {
        val key = key(opener, number)
        val connection = UserConnection(
            transmit = { piece ->
                UserMessages.send(context, user, PIECE, number, quiet = true) {
                    putExtra(OPENER, opener).putExtra(PIECE_KIND, piece.kind.ordinal).putExtra(PIECE_NUMBER, piece.number)
                    piece.bytes?.let { putExtra(BYTES, it) }
                }
            },
            onClosed = { connections.remove(key) },
        )
        connections[key] = connection
        return connection
    }

    private fun key(opener: Int, number: Long) = "$opener:$number"

    // ── The speed test ────────────────────────────────────────────────────────

    /** How long 1 MB takes to [user] and its checksum back; null when it did not get there whole. */
    suspend fun mega(context: Context, user: Int): Long? {
        val connection = connect(context, user, TEST) ?: return null
        val test = scope.async {
            try {
                val bytes = ByteArray(TEST_BYTES).also { java.util.Random(TEST_BYTES.toLong()).nextBytes(it) }
                val began = System.nanoTime()
                DataOutputStream(connection.output).run { writeInt(bytes.size); write(bytes); flush() }
                val same = DataInputStream(connection.input).readLong() == CRC32().apply { update(bytes) }.value
                if (same) (System.nanoTime() - began) / 1_000_000 else null
            } catch (_: IOException) { null }
        }
        // Closing wakes a test that waits for bytes.
        return withTimeoutOrNull(TEST_MS) { test.await() }.also { connection.close() }
    }

    private fun answerTest(connection: UserConnection) {
        try {
            val input = DataInputStream(connection.input)
            val bytes = ByteArray(input.readInt().coerceIn(0, TEST_BYTES)).also { input.readFully(it) }
            DataOutputStream(connection.output).run { writeLong(CRC32().apply { update(bytes) }.value); flush() }
        } catch (_: IOException) {
            // The other side gave up; it says so on its card.
        } finally {
            connection.close()
        }
    }
}
