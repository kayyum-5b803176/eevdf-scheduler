package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.tasklinks.PathStart
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which places are on screen while a group is hidden. */
class ShownPlacesTest {

    private fun task(id: String, parent: String?) = Task(id = id, name = id, priority = 4, timeSliceSeconds = 60L, parentId = parent)

    /** work > book > page, evening; book is a hardlink in evening. */
    private val all = listOf(task("work", null), task("evening", null), task("book", "work"), task("page", "book"))
    private val link = TaskMembership(id = "h", taskId = "book", groupId = "evening")
    private fun without(vararg hidden: String) = placedTasks.shownPlaces(all.filter { it.id !in hidden }, all, placedTasks.rows(listOf(link), emptyList()))

    private val home = PathStart("page", null)
    private val inEvening = PathStart("page", "h")

    @Test fun `started from its home, the home group sleeps`() {
        assertEquals(false to true, without("work").let { it.isShown(home) to it.isShown(inEvening) })
        assertEquals(inEvening, without("work").shownOr(home))
    }

    @Test fun `started from the hardlink, its group sleeps`() {
        assertEquals(true to false, without("evening").let { it.isShown(home) to it.isShown(inEvening) })
        assertEquals(home, without("evening").shownOr(inEvening))
    }

    @Test fun `nothing is hidden, and a place that is shown stays as it is`() {
        assertEquals(listOf(home, inEvening), listOf(home, inEvening).map { without().shownOr(it) })
    }

    @Test fun `the groups to open are those above the place that is shown`() {
        assertEquals(listOf("book", "work"), without().groupsAbove("page"))
        assertEquals(listOf("book", "evening"), without("work").groupsAbove("page"))
    }

    @Test fun `the group in the hardlink sleeps itself, and the task has another home`() {
        val more = all + task("note", "book")
        val note = TaskMembership(id = "n", taskId = "note", groupId = "work")
        val shown = placedTasks.shownPlaces(more.filter { it.id != "book" && it.id != "page" }, more, placedTasks.rows(listOf(link, note), emptyList()))
        assertEquals("started in Evening, inside Book", false, shown.isShown(PathStart("note", "h")))
        assertEquals(PathStart("note", "n"), shown.shownOr(PathStart("note", "h")))
    }

    @Test fun `a finished group hides nothing`() {
        val finished = all.filter { it.id != "work" }
        assertEquals(true, placedTasks.shownPlaces(finished, finished, emptyList()).isShown(home))
        val linked = placedTasks.shownPlaces(finished, finished, placedTasks.rows(listOf(link), emptyList()))
        assertEquals("but it is in no list, so who looks for it takes the hardlink", inEvening, linked.shownOr(home))
    }

    @Test fun `a hardlink inside a hardlink`() {
        val more = all + task("line", "other") + task("other", "work")
        val links = listOf(link, TaskMembership(id = "h2", taskId = "line", groupId = "book"))
        val shown = placedTasks.shownPlaces(more.filter { it.id != "work" && it.id != "other" }, more, placedTasks.rows(links, emptyList()))
        assertEquals(PathStart("line", "h2>h"), shown.shownOr(PathStart("line", null)))
        assertEquals(listOf("book", "evening"), shown.groupsAbove("line"))
    }

    @Test fun `the rows to a task, each with the link that shows it`() {
        assertEquals(listOf(PathStart("page", null), PathStart("book", null), PathStart("work", null)), without().way("page"))
        assertEquals(listOf(PathStart("page", null), PathStart("book", "h"), PathStart("evening", null)), without("work").way("page"))
        assertEquals(setOf("page", "membership:h", "evening"), without("work").rowsTo(listOf("page")))
        assertEquals(setOf("page", "book", "work", "evening"), without().rowsTo(listOf("page", "evening")))
    }

    @Test fun `who holds a task, through every place`() =
        assertEquals(setOf("page", "book", "work", "evening"), placedTasks.groupsHolding(all, placedTasks.rows(listOf(link), emptyList()), setOf("page")))
}
