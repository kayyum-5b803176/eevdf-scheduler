package com.eevdf.capabilities.taskstorage

import org.junit.Assert.assertEquals
import org.junit.Test

/** When a class wake is said to have happened. */
class ClassWakeTimingTest {

    private fun task(id: String, parent: String? = null) = Task(id = id, name = id, priority = 4, timeSliceSeconds = 60L, parentId = parent)
    private fun byId(vararg t: Task) = t.associateBy { it.id }

    @Test fun `a task that woke itself is dated by its own wake time`() {
        val t = task("a")
        assertEquals(1_000L, ClassWakeTiming.wokeAt(t, byId(t), mapOf("a" to 1_000L), fallbackMs = 9_000L))
    }

    @Test fun `a leaf under a woken group is dated by the group's wake time`() {
        val group = task("g")
        val leaf = task("leaf", parent = "g")
        assertEquals(2_000L, ClassWakeTiming.wokeAt(leaf, byId(group, leaf), mapOf("g" to 2_000L), fallbackMs = 9_000L))
    }

    @Test fun `the nearest woken group above is the one that counts`() {
        val outer = task("outer")
        val inner = task("inner", parent = "outer")
        val leaf = task("leaf", parent = "inner")
        val due = mapOf("outer" to 1_000L, "inner" to 3_000L)
        assertEquals(3_000L, ClassWakeTiming.wokeAt(leaf, byId(outer, inner, leaf), due, 9_000L))
    }

    @Test fun `with no known wake time the fallback is used`() {
        val t = task("a")
        assertEquals(9_000L, ClassWakeTiming.wokeAt(t, byId(t), emptyMap(), 9_000L))
    }

    @Test fun `a zero wake time is not a wake time`() {
        val t = task("a")
        assertEquals(9_000L, ClassWakeTiming.wokeAt(t, byId(t), mapOf("a" to 0L), 9_000L))
    }

    @Test fun `a parent loop ends the search`() {
        val a = task("a", parent = "b")
        val b = task("b", parent = "a")
        assertEquals(9_000L, ClassWakeTiming.wokeAt(a, byId(a, b), emptyMap(), 9_000L))
    }
}
