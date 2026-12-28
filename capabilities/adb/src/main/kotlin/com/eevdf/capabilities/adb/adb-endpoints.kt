package com.eevdf.capabilities.adb

import android.content.Context
import android.content.pm.PackageManager
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/** What this capability answers on the packet network. Flat [Fields] both ways. Made at process start (see `ApplicationEntry`). */
class AdbEndpoints(private val appContext: Context, net: CoreRouter) {

    init {
        // {} → {allowed, user}
        net.serve(PERMISSION_CHECK, FILE, EndpointHandler<Fields, Fields> { _ -> Fields.of("allowed" to allowed(), "user" to UserMessages.me) })
        // {} → {allowed, users, user1, ms1 …}, quickest first; takes 10 seconds
        net.serve(USERS_CHECK, FILE, EndpointHandler<Fields, Fields> { _ ->
            val answers = if (allowed()) UserMessages.hello(appContext) else emptyList()
            val list = answers.flatMapIndexed { i, a -> listOf("user${i + 1}" to a.user, "ms${i + 1}" to a.ms) }
            Fields.of("allowed" to allowed(), "users" to answers.size, *list.toTypedArray())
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
