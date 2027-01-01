package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.tasklinks.LinksStart
import com.eevdf.capabilities.taskstorage.scheduling.PlacedTasks
import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

private fun placed(box: Boolean) = CoreRouter(Supervisor(), BusLog()).let { if (box) LinksStart(it); PlacedTasks(it.port(Node("task-storage", "test.kt"))) }

/** The real hardlink box, for every test that needs a list with its hardlinks. */
internal val placedTasks = placed(box = true)

class PlacedTasksTest {

    private fun task(id: String, parent: String?) = Task(id = id, name = id, priority = 4, timeSliceSeconds = 60L, parentId = parent, vruntime = 7.0)
    private val tasks = listOf(task("study", null), task("evening", null), task("book", "study"))
    private val link = TaskMembership(id = "h1", taskId = "book", groupId = "evening", vruntime = 50.0)

    @Test fun `a hardlink is the same task in the other group, with the VRT of that place`() {
        val all = placedTasks.of(tasks, placedTasks.rows(listOf(link), emptyList()))
        assertEquals(tasks, all.take(3))
        assertEquals(tasks[2].copy(id = "membership:h1", parentId = "evening", vruntime = 50.0), all[3])
        assertEquals(4, all.size)
    }

    @Test fun `nothing is asked without hardlinks, and without the box each task is at its home`() {
        assertSame(tasks, placedTasks.of(tasks, emptyList()))
        assertSame(tasks, placed(box = false).of(tasks, placedTasks.rows(listOf(link), emptyList())))
    }
}
