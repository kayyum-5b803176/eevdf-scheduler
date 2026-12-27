package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `alarm/` folder answers to the coordinator (7.80.1). Flat [Fields]. Registered by [AlarmSwitch]. The questions other
 * capabilities ask (`ring.check`, `wake.check`) and the report it hears (`wake.changed`) are served by [AlarmSync] itself.
 */
internal class AlarmEndpoints(private val net: CoreRouter, private val alarms: AlarmSync) {
    fun serve() {
        // {handover} → {}
        net.serve(RING_MODE_WRITE, FILE, EndpointHandler<Fields, Fields> { f ->
            alarms.setRingMode(if (f.boolean("handover")) RingMode.HANDOVER else RingMode.SWARM)
            Fields.EMPTY
        })
        // {} → {}: returns at once; several in a row are one
        net.serve(RING_OWNER_WRITE, FILE, EndpointHandler<Fields, Fields> { _ -> alarms.onLocalAction(); Fields.EMPTY })
        // {} → {}
        net.serve(SCHEDULED_RUN_WRITE, FILE, EndpointHandler<Fields, Fields> { _ -> alarms.onBackground(); Fields.EMPTY })
        // {} → {}
        net.serve(SHARED_ALARM_APPLY, FILE, EndpointHandler<Fields, Fields> { _ -> alarms.afterMerge(); Fields.EMPTY })
    }

    private companion object {
        const val FILE = "alarm-endpoints.kt"
        val RING_MODE_WRITE = Address("multi-device-sync", "alarm", "ring-mode.write")
        val RING_OWNER_WRITE = Address("multi-device-sync", "alarm", "ring-owner.write")
        val SCHEDULED_RUN_WRITE = Address("multi-device-sync", "alarm", "scheduled-run.write")
        val SHARED_ALARM_APPLY = Address("multi-device-sync", "alarm", "shared-alarm.apply")
    }
}
