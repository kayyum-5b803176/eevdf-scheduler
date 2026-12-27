package com.eevdf.capabilities.multidevicesync

import android.util.Log
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node

/**
 * The asking side of the `alarm/` messages (7.80.1): what the coordinator tells it when something happened. Ask without holding the
 * sync lock; it takes the lock itself. One that did not work is noted, and the next change or sync does it again.
 */
internal class AlarmLine(net: CoreRouter) {
    private val port = net.port(Node("multi-device-sync", "alarm-line.kt"))

    /** Handover (only the phone used last rings) or not (every phone rings); one choice for all phones. */
    suspend fun setHandover(on: Boolean) = send(RING_MODE_WRITE, Fields.of("handover" to on))

    /** Something was done on this phone: it is the one in use now. */
    suspend fun usedHere() = send(RING_OWNER_WRITE, Fields.EMPTY)

    /** The app is leaving the screen: which run is this phone's alarm set for? */
    suspend fun noteScheduledRun() = send(SCHEDULED_RUN_WRITE, Fields.EMPTY)

    /** A merge brought changes: stop what was stopped elsewhere, and with the app closed follow the other phone's timer. */
    suspend fun applyShared() = send(SHARED_ALARM_APPLY, Fields.EMPTY)

    private suspend fun send(to: Address, fields: Fields) {
        try { port.askLocal(to, fields, LOCAL_LONG_MS) } catch (e: IllegalStateException) { Log.w("AlarmLine", "$to: ${e.message}") }
    }

    private companion object {
        val RING_MODE_WRITE = Address("multi-device-sync", "alarm", "ring-mode.write")
        val RING_OWNER_WRITE = Address("multi-device-sync", "alarm", "ring-owner.write")
        val SCHEDULED_RUN_WRITE = Address("multi-device-sync", "alarm", "scheduled-run.write")
        val SHARED_ALARM_APPLY = Address("multi-device-sync", "alarm", "shared-alarm.apply")
    }
}
