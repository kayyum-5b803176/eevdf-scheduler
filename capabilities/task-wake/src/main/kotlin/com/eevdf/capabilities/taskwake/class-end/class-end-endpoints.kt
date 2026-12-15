package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `class-end/` folder answers on the packet network (7.55.0), for the folders that used to call it directly: whether any end alert
 * is on, the plan of the next ends, announcing the ends that came due, and "what is running may have changed". Registered by
 * [createClassEnds]. `plan` and `announce` take the [WakeState] lock themselves, so they are sent only by callers that do not hold it.
 */
internal class ClassEndEndpoints(private val s: WakeState, private val ends: ClassEnds) {

    fun serve() {
        // {} → yes when any class-end alert is switched on.
        s.net.serve(ClassEndCalls.ALERTS_ON, "class-end-endpoints.kt", EndpointHandler<Fields, Boolean> { _ -> ends.endAlertsOn() })
        // {now} → when the earliest end still ahead comes, or 0 for none.
        s.net.serve(ClassEndCalls.PLAN, "class-end-endpoints.kt", EndpointHandler<Fields, Long> { f -> ends.planEnds(f.long("now")) ?: 0L })
        // {}: announces the planned ends that have come due.
        s.net.serve(ClassEndCalls.ANNOUNCE, "class-end-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            ends.announceEnds()
            Unit
        })
        // {}: what is running may have changed; the folder looks again in its own time (this answers at once).
        s.net.serve(ClassEndCalls.RUN_STATE_CHANGED, "class-end-endpoints.kt", EndpointHandler<Fields, Unit> { _ -> ends.onRunStateMaybeChanged() })
    }
}
