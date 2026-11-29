package com.eevdf.capabilities.foregroundservice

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

    /** Supplied by the composition layer through [ForegroundServiceController]; see [ForegroundNotificationFactory]. */
    @Volatile var notificationFactory: ForegroundNotificationFactory? = null

    interface Listener {
        /** The service is foreground and showing the primary claim's content; [snapshot] is what it acted on. */
        fun onForeground(snapshot: ForegroundServiceRegistry.Snapshot)

        /** Android refused startForeground(); [ownerIds] were dropped. */
        fun onRefused(ownerIds: List<String>)
    }
}
