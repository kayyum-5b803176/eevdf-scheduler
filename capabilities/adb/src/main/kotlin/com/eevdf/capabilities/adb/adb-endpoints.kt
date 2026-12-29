package com.eevdf.capabilities.adb

import android.content.Context
import android.content.pm.PackageManager
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/** The bytes of one open connection to another user. [close] may be called from any thread and ends it on both sides. */
class AdbConnection internal constructor(val input: InputStream, val output: OutputStream, private val onClose: () -> Unit) {
    fun close() = onClose()
}

/** What this capability answers on the packet network. Flat [Fields] both ways. Made at process start (see `ApplicationEntry`). */
class AdbEndpoints(private val appContext: Context, net: CoreRouter) : CapabilityStart {

    private val port = net.port(Node("adb", FILE))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The test that runs now, or the last one. On its own scope: it goes on when the page that asked is closed (7.84.2). Memory only. */
    private var test: Deferred<Tested>? = null

    /** [megaMs]: how long 1 MB took to each user that answered; -1 when it did not get there. */
    private class Tested(val hello: HelloResult, val megaMs: List<Long>)

    @Synchronized private fun test(start: Boolean): Deferred<Tested>? {
        if (start && test?.isActive != true) test = scope.async {
            val hello = UserMessages.hello(appContext)
            Tested(hello, hello.answers.map { UserConnections.mega(appContext, it.user) ?: -1L })
        }
        return test
    }

    init {
        // {} → {allowed, user}
        net.serve(PERMISSION_CHECK, FILE, EndpointHandler<Fields, Fields> { _ -> Fields.of("allowed" to allowed(), "user" to UserMessages.me) })
        // {start} → {known, refused, own, users, user1, ms1, mega1 …}, quickest first; mega is the time for 1 MB. Joins a test that runs,
        // which takes 10 seconds and up to 40 more for each user;
        // without one, `start` starts it, else the last result comes at once (`known` = false: there was none).
        net.serve(USERS_CHECK, FILE, EndpointHandler<Fields, Fields> { f ->
            val tested = test(f.boolean("start"))?.await() ?: return@EndpointHandler Fields.of("known" to false)
            val result = tested.hello
            val list = result.answers.flatMapIndexed { i, a -> listOf("user${i + 1}" to a.user, "ms${i + 1}" to a.ms, "mega${i + 1}" to tested.megaMs[i]) }
            Fields.of("known" to true, "refused" to result.refused, "own" to result.own, "users" to result.answers.size, *list.toTypedArray())
        })
        // {} → {allowed, users, user1 …}: the other users that answer within 3 seconds
        net.serve(USERS_READ, FILE, EndpointHandler<Fields, Fields> { _ ->
            val answers = UserMessages.hello(appContext, READ_MS).answers
            Fields.of("allowed" to allowed(), "users" to answers.size, *answers.mapIndexed { i, a -> "user${i + 1}" to a.user }.toTypedArray())
        })
        // {address, service} → {id}, or `error` when that user does not answer; takes up to 10 seconds. The address is the user number.
        net.serve(CONNECTION_START, FILE, EndpointHandler<Fields, Fields> { f ->
            val user = f.string("address")
            val service = f.string("service")
            val id = user.toIntOrNull()?.let { UserConnections.start(appContext, it, service) }
            if (id == null) Fields.of("error" to "user $user did not answer") else Fields.of("id" to id)
        })
        // {id} → {}
        net.serve(CONNECTION_STOP, FILE, EndpointHandler<Fields, Fields> { f -> UserConnections.drop(f.long("id")); Fields.EMPTY })
        UserConnections.arrived = { id, user, service ->
            port.multicast(Multicasts.CONNECTION_CHANGED, Fields.of("id" to id, "address" to "$user", "service" to service))
        }
    }

    /**
     * The bytes of connection [id], once: the caller owns them from now on and closes them. Null when there is no such connection (any
     * more). The one thing here that is not asked by message, see the manifest.
     */
    fun open(id: Long): AdbConnection? = UserConnections.open(id)?.let { AdbConnection(it.input, it.output, it::close) }

    private fun allowed() = appContext.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val FILE = "adb-endpoints.kt"
        /** As text: the public Android SDK has no constant for it. */
        const val PERMISSION = "android.permission.INTERACT_ACROSS_USERS"
        val PERMISSION_CHECK = Address("adb", "permission.check")
        val USERS_CHECK = Address("adb", "users.check")
        const val READ_MS = 3_000L
        val USERS_READ = Address("adb", "users.read")
        val CONNECTION_START = Address("adb", "connection.start")
        val CONNECTION_STOP = Address("adb", "connection.stop")
    }
}
