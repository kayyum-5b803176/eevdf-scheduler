package com.eevdf.capabilities.shutdown

import android.app.ActivityManager
import android.app.AlarmManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shuts the app down when asked (7.88.0). Made at process start, so never while the app is down: [ShutdownGate] sees to that. */
class ShutdownEndpoints(private val appContext: Context, net: CoreRouter, private val clock: Clock) : CapabilityStart {

    private val port = net.port(Node("shutdown", FILE))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        // {} → {}, or `error` when it could not be saved. The app ends a moment after the answer.
        net.serve(APP_STOP, FILE, EndpointHandler<Fields, Fields> { _ ->
            if (ShutdownSwitch(appContext.dataDir).down(clock.nowEpochMillis())) {
                scope.launch { end() }
                Fields.EMPTY
            } else Fields.of("error" to "The app could not be shut down: the phone's storage refused it")
        })
    }

    /** Saved already, so whatever happens here the process ends, and the app is down from its next start on. */
    private suspend fun end() {
        try {
            // Whoever has something under way joined this group: it finishes, and starts nothing after that. The sync, for example.
            port.broadcast(FINISH, Unit, timeoutMillis = FINISH_MS)
            appContext.getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
            // The pages save on closing, and changed settings are written a moment after the change.
            delay(SAVE_MS)
            // Before Android 14 an app cannot remove all its alarms at once. One that is left finds nothing to start.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) appContext.getSystemService(AlarmManager::class.java).cancelAll()
            port.call<Fields, Unit>(NOTIFICATION_CANCEL, Fields.of("all" to true), CANCEL_MS)
        } finally {
            Process.killProcess(Process.myPid())
        }
    }

    private companion object {
        const val FILE = "shutdown-endpoints.kt"
        const val FINISH_MS = 5_000L
        const val SAVE_MS = 700L
        const val CANCEL_MS = 1_000L
        val APP_STOP = Address("shutdown", "app.stop")
        val FINISH = Address("group", "app", "app.stop")
        val NOTIFICATION_CANCEL = Address("notification", "cancel")
    }
}
