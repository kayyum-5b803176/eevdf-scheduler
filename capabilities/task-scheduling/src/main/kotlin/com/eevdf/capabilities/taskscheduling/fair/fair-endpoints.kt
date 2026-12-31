package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler

/** What the `fair/` folder answers (7.97.0). Reads nothing and writes nothing: the packet brings all it needs. */
internal class FairEndpoints(private val net: CoreRouter) {
    fun serve() {
        net.serve(FairCalls.VRT, "fair-endpoints.kt", EndpointHandler<VrtQuestion, VrtAnswer> { asked ->
            VrtAnswer(buildMap { for (place in asked.places) VrtRule.now(place.runs, place.moves)?.let { put(place.id, it) } })
        })
    }
}
