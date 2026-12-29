package com.eevdf.capabilities.shutdown

import com.eevdf.capabilities.designsystem.R
import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Plug

/**
 * Turns the whole app off and on again (7.88.0), as `docker stop` and `start` do: the data stays, nothing runs. Made for a test phone that
 * holds a copy of real data and must not ring, notify or sync.
 *
 * `shutdown.app.stop` notes it in a file, lets everyone finish who joined the group `app.stop`, closes the pages and ends the process ([ShutdownEndpoints]). From then on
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
        Address("group", "app", "app.stop"),   // everyone who joined it finishes what it is doing, then does nothing more
        Address("notification", "cancel"),   // all of them, just before the process ends
    )

    override val plugs: List<Plug> = listOf(
        Plug("settings.toolbar", "Hold 3 seconds to shut down", detail = "Shutting down…", icon = R.drawable.outline_power_24, call = Address("shutdown", "app.stop")),
        Plug("settings.menu", "Commands", opens = "com.eevdf.capabilities.shutdown.ShutdownCommandsActivity"),
        Plug("backup.after-restore", "Shut down after restore (for a test phone: nothing rings or syncs)", call = Address("shutdown", "app.stop")),
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: holding the power icon says so and the app stays on.
    }
}
