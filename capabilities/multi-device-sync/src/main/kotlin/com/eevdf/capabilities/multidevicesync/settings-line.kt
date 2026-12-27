package com.eevdf.capabilities.multidevicesync

import android.util.Log
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node

/** The asking side of the `settings/` message (7.80.1). Answered by `settings/settings-sync.kt`. */
internal class SettingsLine(net: CoreRouter) {
    private val port = net.port(Node("multi-device-sync", "settings-line.kt"))

    /** Compare this profile's settings with the shared ones, and share or use what differs. Returns at once; the work goes on by itself. */
    suspend fun apply() {
        try { port.askLocal(SETTINGS_APPLY, Fields.EMPTY, LOCAL_SMALL_MS) } catch (e: IllegalStateException) { Log.w("SettingsLine", "${e.message}") }
    }

    private companion object { val SETTINGS_APPLY = Address("multi-device-sync", "settings", "settings.apply") }
}
