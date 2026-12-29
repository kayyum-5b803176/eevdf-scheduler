package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Connection
import com.eevdf.kernel.network.ConnectionSource
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import java.io.IOException

/** The asking side of the `adb` capability's messages (7.86.0), as [RadioLine] is for other devices: connections to the other users of this phone. */
internal class UserLine(net: CoreRouter, private val sources: Set<ConnectionSource>) {
    private val port = net.port(Node("multi-device-sync", LinkSwitch.FOLDER, "user-line.kt"))

    /** Was the permission given to this user? */
    suspend fun allowed(): Boolean = try { port.askLocal(PERMISSION_CHECK, Fields.EMPTY, SHORT_MS).boolean("allowed") } catch (_: IllegalStateException) { false }

    /** The other users that answer now; takes 3 seconds. */
    suspend fun users(): List<Int> = try {
        val f = port.askLocal(USERS_READ, Fields.EMPTY, SHORT_MS)
        (1..f.long("users").toInt()).map { f.long("user$it").toInt() }
    } catch (_: IllegalStateException) { emptyList() }

    /** The number of a new connection to [user]. Throws when that user does not answer; that takes 10 seconds. */
    @Throws(IOException::class)
    suspend fun connect(user: Int): Long =
        try { port.askLocal(CONNECTION_START, Fields.of("address" to "$user", "service" to SERVICE), CONNECT_MS).long("id") } catch (e: IllegalStateException) { throw IOException(e.message, e) }

    /** The bytes of connection [id], once. */
    fun open(id: Long): Connection? = sources.firstOrNull { it.owner == "adb" }?.open(id)

    /** Closes a connection that is not wanted. */
    suspend fun drop(id: Long) { try { port.askLocal(CONNECTION_STOP, Fields.of("id" to id), SHORT_MS) } catch (_: IllegalStateException) { } }

    companion object {
        /** Tells a connection of the sync between users from any other, also from one with another device. */
        const val SERVICE = "sync-users"
        private const val SHORT_MS = 10L * 1000L
        private const val CONNECT_MS = 60L * 1000L
        private val PERMISSION_CHECK = Address("adb", "permission.check")
        private val USERS_READ = Address("adb", "users.read")
        private val CONNECTION_START = Address("adb", "connection.start")
        private val CONNECTION_STOP = Address("adb", "connection.stop")
    }
}
