package com.eevdf.capabilities.foregroundservice

import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundServiceRegistryTest {

    private fun claim(owner: String, id: Int, type: ForegroundServiceType, text: String = "") =
        ForegroundServiceRequest(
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
        assertEquals(listOf("a", "b"), r.clear())
        assertTrue(r.isEmpty())
    }

    @Test fun `started is announced once per live claim`() {
        val r = ForegroundServiceRegistry()
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        assertTrue(r.markAnnounced("a"))
        assertFalse(r.markAnnounced("a"))
        assertFalse(r.markAnnounced("ghost"))
        r.remove("a")
        r.put(claim("a", 1, ForegroundServiceType.DATA_SYNC))
        assertTrue(r.markAnnounced("a"))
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
