package com.eevdf.capabilities.adb

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts

/**
 * The ONLY capability that talks to the same app in another user of this phone (7.84.0). It can because of a permission that is given
 * with adb, which is where its name comes from. Like `bluetooth` it only carries messages: it knows no tasks, no timers, no sync.
 *
 * It makes and holds connections to other users (7.86.0) and reports one that another user opened ([Multicasts.CONNECTION_CHANGED]). As
 * with `bluetooth`, the bytes of a connection are a stream, which no message can carry: the one who asked opens connection number `id`
 * through an interface of its own, and the composition layer answers it with [AdbEndpoints.open].
 *
 * It also answers a test question, "which other users answer, and how fast is 1 MB?", for phones that do not deliver such messages.
 */
object AdbManifest : CapabilityManifest {
    override val capabilityId = "adb"
    override val shortName = "adb"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    override val serves: Set<Address> = setOf(
        Address("adb", "permission.check"),   // was the permission given to this user?
        Address("adb", "users.check"),        // says hello to the other users and waits for their answers
        Address("adb", "users.read"),         // the other users that can be reached now
        Address("adb", "connection.start"),   // connects to another user; the answer is a number
        Address("adb", "connection.stop"),    // closes a connection that nobody took
    )

    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.CONNECTION_CHANGED)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: the test card shows that nobody answered, and the users of this phone do not hear of
        // each other's changes. Those stay recorded and go across the next time.
    }
}
