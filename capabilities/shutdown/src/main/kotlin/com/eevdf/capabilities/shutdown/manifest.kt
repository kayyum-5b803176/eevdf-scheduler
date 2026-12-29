package com.eevdf.capabilities.shutdown

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address

/**
 * Turns the whole app off and on again (7.88.0), as `docker stop` and `start` do: the data stays, nothing runs. Made for a test phone that
 * holds a copy of real data and must not ring, notify or sync.
 *
 * `shutdown.app.stop` notes it in a file, lets the sync finish, closes the pages and ends the process ([ShutdownEndpoints]). From then on
 * [ShutdownGate] hands Android empty parts, and the page is [ShutdownActivity], with [ShutdownCommandsActivity] behind its menu. Holding its power icon removes the file and starts the
 * app again, which is the same as a start after a reboot.
 */
object ShutdownManifest : CapabilityManifest {
    override val capabilityId = "shutdown"
    override val shortName = "shutdown"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    override val serves: Set<Address> = setOf(
        Address("shutdown", "app.stop"),   // shuts the app down
    )
    override val calls: Set<Address> = setOf(
        Address("multi-device-sync", "full-sync.stop"),   // finish what is being written, then nothing more
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: holding the power icon says so and the app stays on.
    }
}
