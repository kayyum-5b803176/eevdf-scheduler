package com.eevdf.capabilities.foregroundservice

import android.app.Notification
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import java.util.concurrent.ConcurrentHashMap

/**
 * The process-wide meeting point between the bus side
 * ([ForegroundServiceController]) and the Android side ([ForegroundHostService]).
 * A Service is created by the system, not by dependency injection, so it
 * cannot be handed the controller; both reach the same [registry] here instead.
 */
internal object ForegroundServiceHub {

    val registry = ForegroundServiceRegistry()

    /** True from the host service's onCreate to its onDestroy. */
    @Volatile var serviceRunning: Boolean = false

    @Volatile var listener: Listener? = null

    /** The finished notification of each owner, ready before its claim is in the [registry]. It stays after a release: a service that starts late still has to show one. */
    val notifications = ConcurrentHashMap<String, Notification>()

    interface Listener {
        /** The service is foreground and showing the primary claim's content; [snapshot] is what it acted on. */
        fun onForeground(snapshot: ForegroundServiceRegistry.Snapshot)

        /** Android refused startForeground(); the claims [dropped] are gone. */
        fun onRefused(dropped: List<ForegroundServiceRequest>)
    }
}
