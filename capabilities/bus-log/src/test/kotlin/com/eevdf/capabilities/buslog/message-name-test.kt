package com.eevdf.capabilities.buslog

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageNameTest {
    @Test
    fun `both buses read the same way, with no prefix`() {
        assertEquals("sync.remote-applied", MessageName.of("sync.remote-applied"))
        assertEquals("settings-storage.settings.apply", MessageName.of("net:settings-storage/settings.apply"))
        assertEquals("task-wake.alert.card.show", MessageName.of("net:task-wake/alert/card.show"))
        assertEquals("timer.changed", MessageName.of("net:multicast/timer/changed"))
    }

    @Test
    fun `a name chosen in the filter finds its topics again`() {
        val known = listOf("sync.failed", "net:task-storage/press.create", "net:multicast/timer/changed")
        for (t in known) assertEquals(setOf(t), MessageName.topics(setOf(MessageName.of(t)), known))
    }
}
