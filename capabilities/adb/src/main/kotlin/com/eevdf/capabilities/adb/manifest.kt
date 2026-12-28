package com.eevdf.capabilities.adb

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address

/**
 * The ONLY capability that talks to the same app in another user of this phone (7.84.0). It can because of a permission that is given
 * with adb, which is where its name comes from. Like `bluetooth` it only carries messages: it knows no tasks, no timers, no sync.
 *
 * So far it answers one test question, "which other users answer, and how fast is 1 MB?", to find out whether a phone delivers such
 * messages at all, also while the app is closed there. The 1 MB goes over a [UserConnection], which the sync will use next.
 */
object AdbManifest : CapabilityManifest {
    override val capabilityId = "adb"
    override val shortName = "adb"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    override val serves: Set<Address> = setOf(
        Address("adb", "permission.check"),   // was the permission given to this user?
        Address("adb", "users.check"),        // says hello to the other users and waits for their answers
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: the test card shows that nobody answered. Nothing else uses it.
    }
}
