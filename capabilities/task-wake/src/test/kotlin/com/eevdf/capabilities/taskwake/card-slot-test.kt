package com.eevdf.capabilities.taskwake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSlotTest {

    @Test
    fun `an empty slot takes a card`() {
        val slot = CardSlot<String>()
        assertNull(slot.held)
        assertTrue(slot.take("scheduled:a"))
        assertEquals("scheduled:a", slot.held)
    }

    @Test
    fun `the same card taking it again is a refresh`() {
        val slot = CardSlot<String>()
        slot.take("scheduled:a")
        assertTrue(slot.take("scheduled:a"))
        assertEquals("scheduled:a", slot.held)
    }

    @Test
    fun `another card is refused and the holder is unchanged`() {
        val slot = CardSlot<String>()
        slot.take("class:x")
        assertFalse(slot.take("end:y"))
        assertFalse(slot.take("class:z"))
        assertEquals("class:x", slot.held)
    }

    @Test
    fun `only the holder frees it, and then another card can take it`() {
        val slot = CardSlot<String>()
        slot.take("class:x")
        assertFalse(slot.free("end:y"))
        assertEquals("class:x", slot.held)
        assertTrue(slot.free("class:x"))
        assertNull(slot.held)
        assertFalse(slot.free("class:x"))
        assertTrue(slot.take("end:y"))
    }

    @Test
    fun `a class wake that gives up the place lets a class end in`() {
        val slot = CardSlot<String>()
        slot.take("class:x")
        assertFalse(slot.take("end:y"))          // yield has not run yet: refused
        slot.free("class:x")                     // yield
        assertTrue(slot.take("end:y"))
    }
}
