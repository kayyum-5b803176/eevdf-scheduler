package com.eevdf.capabilities.tasklinks

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** Rule 6: each place follows its own group. */
class ShownTest {

    /** work > read, evening > cook; read is a hardlink in evening too. */
    private val homes = listOf(TaskPlace("work", null), TaskPlace("evening", null), TaskPlace("read", "work"), TaskPlace("cook", "evening"))
    private val link = listOf(Hardlink("h", "read", "evening"))

    private fun held(vararg away: String, links: List<Hardlink> = link, homes: List<TaskPlace> = this.homes) = Shown.held(homes, links, away.toSet())

    @Test fun `its home group sleeps, and the hardlink in an awake group stays`() = assertEquals(emptySet<String>(), held("work"))

    @Test fun `without the hardlink it goes with its group`() = assertEquals(setOf("read"), held("work", links = emptyList()))

    @Test fun `the group of the hardlink sleeps, and the home stays`() = assertEquals(setOf("cook"), held("evening"))

    @Test fun `both groups sleep`() = assertEquals(setOf("read", "cook"), held("work", "evening"))

    @Test fun `what is in a group follows it to its other place, at any depth`() {
        val deep = homes + TaskPlace("page", "read") + TaskPlace("line", "page")
        assertEquals(emptySet<String>(), held("work", homes = deep))
        assertEquals(setOf("read", "page", "line", "cook"), held("work", "evening", homes = deep))
        assertEquals("the task itself sleeps", setOf("page", "line"), held("read", homes = deep))
    }

    @Test fun `a sleeping task in a sleeping group is held too, it wakes after the group`() {
        assertEquals(setOf("read"), held("work", "read", links = emptyList()))
        assertEquals(emptySet<String>(), held("work", "read"))
    }

    @Test fun `a group that is not in the question hides no home, and a hardlink in one shows nothing`() {
        assertEquals(emptySet<String>(), held("work", homes = homes + TaskPlace("x", "finished")))
        assertEquals(setOf("read"), held("work", links = listOf(Hardlink("h", "read", "finished"))))
    }

    @Test(timeout = 10_000) fun `a loop ends`() = assertEquals(setOf("a", "b"), held("a", links = emptyList(), homes = listOf(TaskPlace("a", "b"), TaskPlace("b", "a"))))

    @Test fun `the same as walking down from the top list, 20 000 random trees`() {
        val random = Random(1)
        repeat(20_000) {
            val size = 2 + random.nextInt(9)
            val homes = (0 until size).map { TaskPlace("t$it", if (it == 0 || random.nextInt(3) == 0) null else "t${random.nextInt(it)}") }
            val links = (0 until random.nextInt(5)).mapNotNull { n -> (1 + random.nextInt(size - 1)).let { t -> Hardlink("h$n", "t$t", "t${random.nextInt(t)}") } }
            val away = homes.map { it.task }.filter { random.nextInt(4) == 0 }.toSet()
            val content = (homes + links.map { TaskPlace(it.task, it.group) }).groupBy({ it.group }, { it.task })
            val shown = HashSet<String>()
            fun walk(group: String?) { for (task in content[group].orEmpty()) if (task !in away && shown.add(task)) walk(task) }
            walk(null)
            assertEquals(homes.map { it.task }.toSet() - shown, away + Shown.held(homes, links, away))
        }
    }
}
