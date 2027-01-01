package com.eevdf.capabilities.tasklinks

import org.junit.Assert.assertEquals
import org.junit.Test

class LoopsTest {

    private fun found(vararg homes: Pair<String, String?>) = Loops.toTopList(homes.map { TaskPlace(it.first, it.second) })

    @Test fun `a normal tree has none`() = assertEquals(emptyList<String>(), found("a" to null, "b" to "a", "x" to "b", "y" to "gone"))

    @Test fun `one of each loop, whatever the order`() {
        assertEquals(listOf("a"), found("b" to "a", "a" to "b"))
        assertEquals(listOf("a"), found("a" to "b", "b" to "a"))
        assertEquals(listOf("a", "d"), found("c" to "a", "b" to "c", "a" to "b", "e" to "d", "d" to "e", "top" to null).sorted())
    }

    @Test fun `what hangs on a loop stays where it is`() = assertEquals(listOf("m"), found("a" to "m", "m" to "z", "z" to "m", "x" to "a"))

    @Test fun `a group that is its own home`() = assertEquals(listOf("a"), found("a" to "a"))
}
