package com.eevdf.capabilities.adb

import android.content.Context
import android.content.pm.PackageManager
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/** What this capability answers on the packet network. Flat [Fields] both ways. Made at process start (see `ApplicationEntry`). */
class AdbEndpoints(private val appContext: Context, net: CoreRouter) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The test that runs now, or the last one. On its own scope: it goes on when the page that asked is closed (7.84.2). Memory only. */
    private var test: Deferred<HelloResult>? = null

    @Synchronized private fun test(start: Boolean): Deferred<HelloResult>? {
        if (start && test?.isActive != true) test = scope.async { UserMessages.hello(appContext) }
        return test
    }

    init {
        // {} → {allowed, user}
        net.serve(PERMISSION_CHECK, FILE, EndpointHandler<Fields, Fields> { _ -> Fields.of("allowed" to allowed(), "user" to UserMessages.me) })
        // {start} → {known, refused, own, users, user1, ms1 …}, quickest first. Joins a test that runs, which takes 10 seconds in all;
        // without one, `start` starts it, else the last result comes at once (`known` = false: there was none).
        net.serve(USERS_CHECK, FILE, EndpointHandler<Fields, Fields> { f ->
            val result = test(f.boolean("start"))?.await() ?: return@EndpointHandler Fields.of("known" to false)
            val list = result.answers.flatMapIndexed { i, a -> listOf("user${i + 1}" to a.user, "ms${i + 1}" to a.ms) }
            Fields.of("known" to true, "refused" to result.refused, "own" to result.own, "users" to result.answers.size, *list.toTypedArray())
        })
    }

    private fun allowed() = appContext.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val FILE = "adb-endpoints.kt"
        /** As text: the public Android SDK has no constant for it. */
        const val PERMISSION = "android.permission.INTERACT_ACROSS_USERS"
        val PERMISSION_CHECK = Address("adb", "permission.check")
        val USERS_CHECK = Address("adb", "users.check")
    }
}
