package com.eevdf.capabilities.foregroundservice

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.eevdf.kernel.eventbus.ForegroundServiceType

/**
 * The app's one foreground service. It holds no feature logic: on every start
 * command it reads the claims in [ForegroundServiceHub.registry] and makes
 * Android's view match them.
 *
 *  - Each notification was made before the service was started (`notification.create`, 7.94.2), so nothing here waits for the bus.
 *  - There is NO placeholder notification. Every startForeground() carries the
 *    real content of the primary claim, so a "Starting…" notification cannot
 *    exist. Every change goes through this same startForeground() call, so
 *    there is no second route that could land out of order.
 *  - With no claims left it removes its notification and stops.
 *  - If Android started it for a claim that was released before this ran, the
 *    startForeground() promise is still kept, with that claim's real content,
 *    and the service then stops at once.
 *  - It stops with stopSelf(startId), never stopSelf(): a claim that arrives
 *    while a release is being handled (pause-then-start) keeps the service alive.
 */
class ForegroundHostService : Service() {

    private var isForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ForegroundServiceHub.serviceRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Only a start made with startForegroundService() owes Android a startForeground().
        val owesPromise = intent?.getBooleanExtra(EXTRA_OWES_PROMISE, false) == true
        reconcile(startId, owesPromise)
        // A system restart (null intent, empty registry) has nothing to show;
        // owners re-request when their feature starts again.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        ForegroundServiceHub.serviceRunning = false
        super.onDestroy()
    }

    private fun reconcile(startId: Int, owesPromise: Boolean) {
        val hub = ForegroundServiceHub
        val snapshot = hub.registry.snapshot()
        val primary = snapshot.primary

        if (primary == null) {
            // Keep the promise Android is waiting on, with real content, before leaving.
            val last = snapshot.lastReleased
            if (owesPromise && !isForeground && last != null) {
                try { promote(last.content.id, last, setOf(last.type)) } catch (_: Exception) { }
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            isForeground = false
            // stopSelf(startId), not stopSelf(): a claim that arrived while this command ran has
            // a newer start id and must keep the service alive instead of being destroyed with it.
            stopSelf(startId)
            return
        }

        // The primary's notification is the service's now, not a plain one.
        hub.registry.forgetPosted(primary.ownerId)
        try {
            promote(primary.content.id, primary, snapshot.types)
        } catch (_: Exception) {
            // Not allowed to run (started from the background, missing permission for the
            // type, ...). Drop the claims and tell their owners.
            val refused = hub.registry.clear()
            isForeground = false
            stopSelf(startId)
            hub.listener?.onRefused(refused)
            return
        }
        hub.listener?.onForeground(snapshot)
    }

    private fun promote(
        id: Int,
        request: com.eevdf.kernel.eventbus.ForegroundServiceRequest,
        types: Set<ForegroundServiceType>,
    ) {
        val notification = ForegroundServiceHub.notifications[request.ownerId]
            ?: throw IllegalStateException("No notification for ${request.ownerId}")
        ServiceCompat.startForeground(this, id, notification, typeMask(types))
        isForeground = true
    }

    private fun typeMask(types: Set<ForegroundServiceType>): Int {
        var mask = 0
        for (t in types) mask = mask or when (t) {
            ForegroundServiceType.DATA_SYNC        -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            ForegroundServiceType.CONNECTED_DEVICE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            ForegroundServiceType.SPECIAL_USE      -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        return mask
    }

    internal companion object {
        private const val EXTRA_OWES_PROMISE = "owes_promise"

        /** Start (or re-evaluate) the service. Android now expects startForeground(), which reconcile() always makes. */
        fun startForeground(context: Context) {
            context.startForegroundService(
                Intent(context, ForegroundHostService::class.java).putExtra(EXTRA_OWES_PROMISE, true)
            )
        }

        /** Ask an already-running service to re-evaluate (a claim left). A plain start: no startForeground() promise is created. */
        fun reconcile(context: Context) {
            context.startService(Intent(context, ForegroundHostService::class.java))
        }
    }
}
