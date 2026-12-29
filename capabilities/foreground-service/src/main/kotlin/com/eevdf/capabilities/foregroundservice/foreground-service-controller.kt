package com.eevdf.capabilities.foregroundservice

import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.eventbus.ForegroundClaimResult
import android.content.Context
import android.content.Intent
import android.util.Log
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceStarted
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.toFields
import com.eevdf.kernel.network.toForegroundServiceRequest

/**
 * This capability's bus wiring. Features ask; the answer comes back as an event:
 *
 *   foreground.claim.start (the request as flat fields) → reply HELD | REFUSED; later the event started (owner, notification)
 *                                                               or refused (owner)
 *   foreground.claim.stop  (owner)                    → reply Unit; the event stopped (owner)
 *
 * A claim for an owner that is already held replaces its content — that is how
 * a feature updates what its notification says. Notifications of claims that
 * are not the service's primary one are shown by `notification` over the bus.
 */
class ForegroundServiceController(
    private val appContext: Context,
    private val bus: EventBus,
    private val net: CoreRouter,
    /** Builds the finished notification the service hands to startForeground(); see [ForegroundNotificationFactory]. */
    private val notificationFactory: ForegroundNotificationFactory,
) {

    private val registry get() = ForegroundServiceHub.registry
    // Callbacks from the service are not suspend; publish is.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val port = net.port(Node(CAPABILITY_ID, "foreground-service-controller.kt"))
    /** A post and the cancel of the same claim never overtake each other. */
    private val notices = Mutex()

    private fun start(request: ForegroundServiceRequest): ForegroundClaimResult {
        val isNew = registry.put(request)
        try {
            ForegroundHostService.startForeground(appContext)
        } catch (_: Exception) {
            // Android refused to start it (e.g. the app is not on screen and may not start one).
            if (isNew) registry.remove(request.ownerId)
            reportRefused(request.ownerId)
            return ForegroundClaimResult.REFUSED
        }
        return ForegroundClaimResult.HELD
    }

    /** Heard by every owner; each looks whether the name is its own. */
    private fun reportRefused(ownerId: String) {
        port.multicast(Multicasts.SERVICE_CLAIM_CHANGED, Fields.of("owner" to ownerId, "state" to "refused"))
    }

    private fun stop(ownerId: String) {
        val released = registry.remove(ownerId) ?: return
        scope.launch {
            // Only what was posted is cancelled (7.94.1); the notification of the service itself goes with the service.
            if (released.posted) notices.withLock { port.call<Fields, Unit>(NOTIFICATION_CANCEL, Fields.of("id" to released.request.content.id)) }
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
            val all = listOfNotNull(snapshot.primary) + snapshot.others
            // Worker services first, on the service's own (main) thread: the process is foreground
            // now, so these plain starts are allowed even though the request came from the background.
            val launched = HashMap<String, List<String>>()
            for (request in all) {
                val started = registry.drainLaunches(request.ownerId).mapNotNull { launch ->
                    try {
                        appContext.startService(
                            Intent().setClassName(appContext.packageName, launch.className).setAction(launch.action)
                        )
                        "${launch.className.substringAfterLast('.')}/${launch.action}"
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not start ${launch.className} for ${request.ownerId}", e)
                        null
                    }
                }
                if (started.isNotEmpty()) launched[request.ownerId] = started
            }
            scope.launch {
                for (request in all) {
                    if (registry.markAnnounced(request.ownerId)) {
                        bus.publish(
                            Topics.FOREGROUND_SERVICE_STARTED,
                            ForegroundServiceStarted(
                                ownerId = request.ownerId,
                                notificationId = request.content.id,
                                title = request.content.title,
                                text = request.content.text,
                                launched = launched[request.ownerId].orEmpty(),
                            ),
                            CAPABILITY_ID,
                        )
                    }
                }
                for (request in snapshot.others) {
                    notices.withLock {
                        if (registry.markPosted(request.ownerId, request.content)) port.call<Fields, Unit>(NOTIFICATION_POST, request.content.toFields())
                    }
                }
            }
        }

        override fun onRefused(ownerIds: List<String>) {
            for (owner in ownerIds) reportRefused(owner)
        }
    }

    // Last member before the companion: property initializers above (scope, serviceListener)
    // must have run before this registers anything.
    init {
        ForegroundServiceHub.notificationFactory = notificationFactory
        ForegroundServiceHub.listener = serviceListener
        net.serve(CLAIM_START, "foreground-service-controller.kt", EndpointHandler<Fields, ForegroundClaimResult> { start(it.toForegroundServiceRequest()) })
        net.serve(CLAIM_STOP, "foreground-service-controller.kt", EndpointHandler<String, Unit> { stop(it) })
    }

    private companion object {
        const val CAPABILITY_ID = "foreground-service"
        const val TAG = "ForegroundService"
        val NOTIFICATION_POST = Address("notification", "post")
        val NOTIFICATION_CANCEL = Address("notification", "cancel")
        val CLAIM_START = Address("foreground-service", "claim.start")
        val CLAIM_STOP = Address("foreground-service", "claim.stop")
    }
}
