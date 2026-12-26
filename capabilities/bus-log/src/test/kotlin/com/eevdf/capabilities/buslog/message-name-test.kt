package com.eevdf.capabilities.buslog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class MessageNameTest {
    @Before fun names() { MessageName.owners = mapOf("settings-storage" to "settings", "task-wake" to "wake", "task-storage" to "task") }
    @After fun forget() { MessageName.owners = emptyMap() }

    @Test
    fun `a title is the short owner, the thing and the action`() {
        assertEquals("sync.remote-applied", MessageName.of("sync.remote-applied"))
        assertEquals("settings.values.apply", MessageName.of("net:settings-storage/values.apply"))
        assertEquals("wake.card.show", MessageName.of("net:task-wake/alert/card.show"))
        assertEquals("timer.changed", MessageName.of("net:multicast/timer/changed"))
        assertEquals("new-one.x.read", MessageName.of("net:new-one/folder/x.read"))
    }

    @Test
    fun `a name chosen in the filter finds its topics again`() {
        val known = listOf("sync.failed", "net:task-storage/press.create", "net:multicast/timer/changed")
        for (t in known) assertEquals(setOf(t), MessageName.topics(setOf(MessageName.of(t)), known))
    }
}
