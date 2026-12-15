package com.eevdf.capabilities.taskwake

import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/**
 * What the `class-wake/` folder answers on the packet network (7.52.0): `replan` (7.55.0) and `yield`, sent by `class-end/` when a class end's card takes the
 * place of a class wake's card. The class wake's own folder does the giving up (clears its own marker and its own waiting list), so
 * `class-end/` no longer writes either. The sender holds the [WakeState] lock while it waits, so the handler does not take it.
 * Registered by [createClassWakes].
 */
internal class ClassWakeEndpoints(private val s: WakeState, private val wakes: ClassWakes) {

    fun serve() {
        s.net.serve(ClassWakeCalls.YIELD, "class-wake-endpoints.kt", EndpointHandler<Fields, Unit> { _ ->
            wakes.giveUpCardLocked()
        })
        // {}: plans the next class alarm again (7.55.0). Takes the lock only inside, so its sender must not hold it.
        s.net.serve(ClassWakeCalls.REPLAN, "class-wake-endpoints.kt", EndpointHandler<Fields, Unit> { _ -> wakes.replan() })
    }
}
