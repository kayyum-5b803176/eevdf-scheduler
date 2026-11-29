package com.eevdf.capabilities.foregroundservice

import android.content.Context
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceStarted
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * This capability's bus wiring. Features ask; the answer comes back as an event:
 *
 *   foreground-service.start-requested (ForegroundServiceRequest) → started (owner, notification) | refused (owner)
 *   foreground-service.stop-requested  (owner)                    → stopped (owner)
 *
 * A claim for an owner that is already held replaces its content — that is how
 * a feature updates what its notification says. Notifications of claims that
 * are not the service's primary one are shown by `notification` over the bus.
 */
class ForegroundServiceController(
    private val appContext: Context,
    private val bus: EventBus,
) {

    private val registry get() = ForegroundServiceHub.registry
    // Callbacks from the service are not suspend; publish is.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun start(request: ForegroundServiceRequest) {
        val isNew = registry.put(request)
        try {
            ForegroundHostService.startForeground(appContext)
        } catch (_: Exception) {
            // Android refused to start it (e.g. the app is not on screen and may not start one).
            if (isNew) registry.remove(request.ownerId)
            scope.launch { bus.publish(Topics.FOREGROUND_SERVICE_REFUSED, request.ownerId, CAPABILITY_ID) }
        }
    }

    private fun stop(ownerId: String) {
        val released = registry.remove(ownerId) ?: return
        // Not the service's notification (or the service is leaving anyway): take the plain one down.
        scope.launch {
            bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, released.content.id, CAPABILITY_ID)
            bus.publish(Topics.FOREGROUND_SERVICE_STOPPED, ownerId, CAPABILITY_ID)
        }
        if (ForegroundServiceHub.serviceRunning) {
            try { ForegroundHostService.reconcile(appContext) } catch (_: Exception) { }
        }
    }

    // ── From the service ─────────────────────────────────────────────────────
    //
    // A private object, not a supertype of this class: the listener and the
    // snapshot are module-internal, this class is public.

    private val serviceListener = object : ForegroundServiceHub.Listener {

        override fun onForeground(snapshot: ForegroundServiceRegistry.Snapshot) {
            scope.launch {
                for (request in listOfNotNull(snapshot.primary) + snapshot.others) {
                    if (registry.markAnnounced(request.ownerId)) {
                        bus.publish(
                            Topics.FOREGROUND_SERVICE_STARTED,
                            ForegroundServiceStarted(
                                ownerId = request.ownerId,
                                notificationId = request.content.id,
                                title = request.content.title,
                                text = request.content.text,
                            ),
                            CAPABILITY_ID,
                        )
                    }
                }
                for (request in snapshot.others) {
                    if (registry.markPosted(request.ownerId, request.content)) {
                        bus.publish(Topics.NOTIFICATION_POST_REQUESTED, request.content, CAPABILITY_ID)
                    }
                }
            }
        }

        override fun onRefused(ownerIds: List<String>) {
            scope.launch {
                for (owner in ownerIds) bus.publish(Topics.FOREGROUND_SERVICE_REFUSED, owner, CAPABILITY_ID)
            }
        }
    }

    // Last member before the companion: property initializers above (scope, serviceListener)
    // must have run before this registers anything.
    init {
        ForegroundServiceHub.listener = serviceListener
        bus.subscribe(Topics.FOREGROUND_SERVICE_START_REQUESTED, CAPABILITY_ID) { start(it) }
        bus.subscribe(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, CAPABILITY_ID) { stop(it) }
    }

    private companion object {
        const val CAPABILITY_ID = "foreground-service"
    }
}
