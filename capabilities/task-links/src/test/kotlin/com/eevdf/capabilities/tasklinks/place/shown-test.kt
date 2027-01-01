package com.eevdf.capabilities.tasklinks

import org.junit.Assert.assertEquals
import org.junit.Test

/** Rule 6: each place follows its own group. */
class ShownTest {

    /** work > read, evening > cook; read is a hardlink in evening too. */
    private val homes = listOf(TaskHome("work", null), TaskHome("evening", null), TaskHome("read", "work"), TaskHome("cook", "evening"))
    private val link = listOf(hardlink("h", "read", "evening"))

    private fun held(vararg away: String, links: List<Link> = link, homes: List<TaskHome> = this.homes) = Shown.held(placesOf(homes, links), away.toSet())

    @Test fun `its home group sleeps, and the hardlink in an awake group stays`() = assertEquals(emptySet<String>(), held("work"))

    @Test fun `without the hardlink it goes with its group`() = assertEquals(setOf("read"), held("work", links = emptyList()))

    @Test fun `the group of the hardlink sleeps, and the home stays`() = assertEquals(setOf("cook"), held("evening"))

    @Test fun `both groups sleep`() = assertEquals(setOf("read", "cook"), held("work", "evening"))

    @Test fun `what is in a group follows it to its other place, at any depth`() {
        val deep = homes + TaskHome("page", "read") + TaskHome("line", "page")
        assertEquals(emptySet<String>(), held("work", homes = deep))
        assertEquals(setOf("read", "page", "line", "cook"), held("work", "evening", homes = deep))
        assertEquals("the task itself sleeps", setOf("page", "line"), held("read", homes = deep))
    }

    @Test fun `a sleeping task in a sleeping group is held too, it wakes after the group`() {
        assertEquals(setOf("read"), held("work", "read", links = emptyList()))
        assertEquals(emptySet<String>(), held("work", "read"))
    }

    @Test fun `a group that is not in the question hides no home, and a hardlink in one shows nothing`() {
        assertEquals(emptySet<String>(), held("work", homes = homes + TaskHome("x", "finished")))
        assertEquals(setOf("read"), held("work", links = listOf(hardlink("h", "read", "finished"))))
    }

    @Test(timeout = 10_000) fun `a loop ends`() = assertEquals(setOf("a", "b"), held("a", links = emptyList(), homes = listOf(TaskHome("a", "b"), TaskHome("b", "a"))))

    @Test fun `an arrow does not keep a task on screen`() = assertEquals(setOf("read"), held("work", links = listOf(symlink("s", "read", "evening"))))
}
