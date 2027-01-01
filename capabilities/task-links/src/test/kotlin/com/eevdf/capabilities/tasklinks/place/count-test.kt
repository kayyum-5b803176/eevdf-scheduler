package com.eevdf.capabilities.tasklinks

import org.junit.Assert.assertEquals
import org.junit.Test

/** Rule 11: the number on a group is what is seen when it is opened. */
class CountTest {

    /** work > read; evening > cook; book > p1, p2. Read and the group book are hardlinks in evening. */
    private val homes = listOf("work" to null, "evening" to null, "library" to null, "read" to "work", "cook" to "evening", "book" to "library", "p1" to "book", "p2" to "book").map { TaskHome(it.first, it.second) }
    private val links = listOf(hardlink("r", "read", "evening"), hardlink("b", "book", "evening"))
    private val groups = setOf("work", "evening", "library", "book")

    private fun inside(links: List<Link> = this.links, hidden: Map<String, Set<String>> = emptyMap(), homes: List<TaskHome> = this.homes) = Count.inside(placesOf(homes, links), groups, hidden)
    private fun Map<PathStart, Content>.of(task: String, link: String? = null) = this[PathStart(task, link)]?.let { it.groups to it.tasks }

    @Test fun `hardlinks count, and what is inside them`() {
        assertEquals(1 to 4, inside().of("evening"))
        assertEquals("homes only", 0 to 1, inside(links = emptyList()).of("evening"))
        assertEquals(0 to 2, inside().of("book", "b"))
    }

    @Test fun `an arrow does not count`() = assertEquals(0 to 1, inside(links = listOf(symlink("s", "read", "evening"))).of("evening"))

    @Test fun `what a hardlink hides is not counted there, and everywhere else it is`() {
        val some = inside(hidden = mapOf("b" to setOf("p1")))
        assertEquals(listOf(1 to 3, 0 to 1, 0 to 2, 1 to 2), listOf(some.of("evening"), some.of("book", "b"), some.of("book"), some.of("library")))
    }

    @Test fun `a hidden hardlink is named by its link, not by its task`() {
        val more = links + hardlink("w", "evening", "work")
        assertEquals(2 to 5, inside(more).of("work"))
        assertEquals(1 to 3, inside(more, hidden = mapOf("w" to setOf("b"))).of("work"))
    }

    @Test fun `a task in two groups inside is seen twice and counts twice`() =
        assertEquals(2 to 5, Count.inside(placesOf(homes + TaskHome("sub", "evening"), links + hardlink("x", "read", "sub")), groups + "sub", emptyMap()).of("evening"))

    @Test(timeout = 10_000) fun `a loop ends`() { inside(homes = listOf(TaskHome("work", "evening"), TaskHome("evening", "work")), links = emptyList()) }
}
