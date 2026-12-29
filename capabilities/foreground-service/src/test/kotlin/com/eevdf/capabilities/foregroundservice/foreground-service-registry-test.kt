package com.eevdf.capabilities.foregroundservice

import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import com.eevdf.kernel.eventbus.ServiceLaunch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundServiceRegistryTest {

    private fun claim(owner: String, id: Int, type: ForegroundServiceType, text: String = "", launch: ServiceLaunch? = null) =
        ForegroundServiceRequest(
            launch = launch,
            ownerId = owner,
            type = type,
            content = NotificationContent(
                id = id, channelId = "c$id", channelName = "n$id",
                importance = NotificationImportance.LOW, title = owner, text = text,
                icon = NotificationIconKind.SYNC,
            ),
        )

    @Test fun `empty registry has no primary`() {
        val s = ForegroundServiceRegistry().snapshot()
        assertNull(s.primary)
        assertTrue(s.others.isEmpty())
        assertTrue(s.types.isEmpty())
    }

    @Test fun `oldest claim is primary and stays primary when it is updated`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        r.put(claim("b", 2, ForegroundServiceType.CONNECTED_DEVICE))
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC, text = "updated"))
        val s = r.snapshot()
        assertEquals("a", s.primary?.ownerId)
        assertEquals("updated", s.primary?.content?.text)
        assertEquals(listOf("b"), s.others.map { it.ownerId })
    }

    @Test fun `put reports whether the owner is new`() {
        val r = ForegroundServiceRegistry()
        assertTrue(r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC)))
        assertFalse(r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC)))
    }

    @Test fun `types are the union of the live claims`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        r.put(claim("b", 2, ForegroundServiceType.CONNECTED_DEVICE))
        assertEquals(setOf(ForegroundServiceType.DATA_SYNC, ForegroundServiceType.CONNECTED_DEVICE), r.snapshot().types)
        r.remove("a")
        assertEquals(setOf(ForegroundServiceType.CONNECTED_DEVICE), r.snapshot().types)
    }

    @Test fun `when the primary leaves the next oldest takes over`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        r.put(claim("b", 2, ForegroundServiceType.DATA_SYNC))
        r.remove("a")
        assertEquals("b", r.snapshot().primary?.ownerId)
    }

    @Test fun `removing an unknown owner returns null`() {
        assertNull(ForegroundServiceRegistry().remove("nobody"))
    }

    @Test fun `last released claim is remembered once the registry is empty`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        r.remove("a")
        val s = r.snapshot()
        assertNull(s.primary)
        assertEquals("a", s.lastReleased?.ownerId)
        assertTrue(r.isEmpty())
    }

    @Test fun `clear returns the held owners`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        r.put(claim("b", 2, ForegroundServiceType.DATA_SYNC))
        r.markPosted("b", claim("b", 2, ForegroundServiceType.DATA_SYNC).content)
        // The posted one has to be cancelled when Android refuses the service.
        assertEquals(listOf("a" to false, "b" to true), r.clear().map { it.request.ownerId to it.posted })
        assertTrue(r.isEmpty())
    }

    @Test fun `each request is announced once`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        assertTrue(r.markAnnounced("a"))
        assertFalse(r.markAnnounced("a"))
        assertFalse(r.markAnnounced("ghost"))
        // The same owner asking again is a new request and is announced again.
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC, text = "update"))
        assertTrue(r.markAnnounced("a"))
        r.remove("a")
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        assertTrue(r.markAnnounced("a"))
    }

    @Test fun `launches are returned once, in the order requested`() {
        val r = ForegroundServiceRegistry()
        val started = ServiceLaunch("com.x.Worker", "START")
        val ended = ServiceLaunch("com.x.Worker", "END")
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC, launch = started))
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC, launch = ended))
        assertEquals(listOf(started, ended), r.drainLaunches("a"))
        assertTrue(r.drainLaunches("a").isEmpty())
    }

    @Test fun `a request without a launch queues nothing, and release drops pending launches`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        assertTrue(r.drainLaunches("a").isEmpty())
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC, launch = ServiceLaunch("com.x.Worker", "START")))
        r.remove("a")
        assertTrue(r.drainLaunches("a").isEmpty())
    }

    @Test fun `a released claim says whether its notification was posted, or was the service's own`() {
        val r = ForegroundServiceRegistry()
        val own = claim("a", 1, ForegroundServiceType.DATA_SYNC)
        val second = claim("b", 2, ForegroundServiceType.DATA_SYNC)
        r.put(own); r.put(second)
        r.markPosted("b", second.content)
        assertEquals(false, r.remove("a")?.posted)
        assertEquals(true, r.remove("b")?.posted)
        // Posted first, then the service's own because the older claim left: the service takes it down.
        r.put(own); r.put(second)
        r.markPosted("b", second.content)
        r.remove("a")
        r.forgetPosted("b")
        assertEquals(false, r.remove("b")?.posted)
    }

    @Test fun `unchanged content is not posted twice`() {
        val r = ForegroundServiceRegistry()
        val c = claim("a", 1, ForegroundServiceType.DATA_SYNC)
        r.put(c)
        assertTrue(r.markPosted("a", c.content))
        assertFalse(r.markPosted("a", c.content))
        assertTrue(r.markPosted("a", c.content.copy(text = "new")))
        assertFalse(r.markPosted("ghost", c.content))
    }
}
