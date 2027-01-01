package com.eevdf.capabilities.tasklinks

import org.junit.Assert.assertEquals
import org.junit.Test

class PathTest {

    /** study > book; life > evening > math > x; evening is a hardlink in weekend, math one in study. */
    private val homes = listOf("study" to null, "life" to null, "weekend" to null, "book" to "study", "evening" to "life", "math" to "evening", "x" to "math", "lost" to "gone").map { TaskHome(it.first, it.second) }
    private val links = listOf(hardlink("b", "book", "evening"), hardlink("e", "evening", "weekend"), hardlink("m", "math", "study"))

    private fun above(task: String, hardlink: String? = null, homes: List<TaskHome> = this.homes) = Path.above(placesOf(homes, links), listOf(PathStart(task, hardlink))).single()

    @Test fun `by the home`() = assertEquals(listOf("math", "evening", "life"), above("x").groups)

    @Test fun `through its own hardlink`() {
        assertEquals(listOf("evening", "life"), above("book", "b").groups)
        assertEquals(true to true, above("book", "b").let { it.toTop to it.through })
    }

    @Test fun `through the hardlink of a group above it, and by the home above that`() {
        assertEquals(listOf("math", "study"), above("x", "m").groups)
        assertEquals(listOf("math", "evening", "weekend"), above("x", "e").groups)
        assertEquals("up to the group of the link", listOf(1, 2, 3, 0), listOf(above("book", "b"), above("x", "m"), above("x", "e"), above("x")).map { it.toLink })
    }

    @Test fun `a hardlink that does not lead there, or is gone, changes nothing`() {
        assertEquals(listOf("study") to false, above("book", "m").let { it.groups to it.through })
        assertEquals(listOf("study") to false, above("book", "gone").let { it.groups to it.through })
    }

    @Test fun `it says when the way does not reach the top list`() {
        assertEquals(listOf("gone") to false, above("lost").let { it.groups to it.toTop })
        assertEquals(emptyList<String>() to false, above("nobody").let { it.groups to it.toTop })
        assertEquals(emptyList<String>() to true, above("study").let { it.groups to it.toTop })
    }

    @Test fun `a loop ends`() = assertEquals(listOf("b") to false, above("a", homes = listOf(TaskHome("a", "b"), TaskHome("b", "a"))).let { it.groups to it.toTop })
}
