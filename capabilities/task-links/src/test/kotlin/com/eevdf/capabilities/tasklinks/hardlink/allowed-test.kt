package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.supervisor.Supervisor
import org.junit.Assert.assertEquals
import org.junit.Test

class AllowedTest {

    /** work > math > x, and math is a hardlink in evening too. */
    private val places = listOf(
        TaskPlace("work", null), TaskPlace("evening", null), TaskPlace("other", null),
        TaskPlace("math", "work"), TaskPlace("x", "math"), TaskPlace("math", "evening"),
    )
    private val groups = listOf("work", "evening", "other", "math")

    private fun refused(task: String, places: List<TaskPlace> = this.places) = Allowed.refused(task, groups, places)

    @Test fun `a group may not go into itself or into what is in it`() =
        assertEquals(mapOf("work" to Refusal.INSIDE_ITSELF, "math" to Refusal.INSIDE_ITSELF), refused("work"))

    @Test fun `a hardlink counts as being in it`() =
        assertEquals(mapOf("evening" to Refusal.INSIDE_ITSELF, "math" to Refusal.INSIDE_ITSELF), refused("evening"))

    @Test fun `once in a group is enough, as home or as hardlink`() =
        assertEquals(mapOf("work" to Refusal.ALREADY_THERE, "evening" to Refusal.ALREADY_THERE, "math" to Refusal.INSIDE_ITSELF), refused("math"))

    @Test fun `a task may go into every other group`() = assertEquals(mapOf("math" to Refusal.ALREADY_THERE), refused("x"))

    @Test fun `it ends when the data has a loop`() {
        val loop = listOf(TaskPlace("work", "math"), TaskPlace("math", "work"))
        assertEquals(mapOf("work" to Refusal.INSIDE_ITSELF, "math" to Refusal.INSIDE_ITSELF), refused("work", loop))
        assertEquals(mapOf("other" to Refusal.INSIDE_ITSELF), refused("other", loop))
    }

    @Test fun `it answers through its socket, and without the box says that it does not know`() {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskLinksManifest)))
        val line = net.port(Node("task-links", "x.kt")).connect(HardlinkPlug.CHECK)
        val question = HardlinkCheck("x", groups, places)
        assertEquals(false, line.ask(question).known)
        val loops = net.port(Node("task-links", "x.kt")).connect(HardlinkPlug.SELECT)
        assertEquals(false, loops.ask(HomeLoops(places)).known)
        val read = net.port(Node("task-links", "x.kt")).connect(HardlinkPlug.READ)
        assertEquals(false, read.ask(HardlinkTree(places, emptyList())).known)
        val path = net.port(Node("task-links", "x.kt")).connect(HardlinkPlug.PATH)
        assertEquals(false, path.ask(PathQuestion(places, emptyList(), listOf(PathStart("x", null)))).known)
        val shown = net.port(Node("task-links", "x.kt")).connect(HardlinkPlug.SHOWN)
        assertEquals(false, shown.ask(ShownQuestion(places, emptyList(), setOf("math"))).known)
        LinksStart(net)
        assertEquals(setOf("x"), shown.ask(ShownQuestion(places, emptyList(), setOf("math"))).held)
        assertEquals(listOf("math", "work"), path.ask(PathQuestion(places.take(5), emptyList(), listOf(PathStart("x", null)))).paths.single().groups)
        assertEquals(true to mapOf("math" to Refusal.ALREADY_THERE), line.ask(question).let { it.known to it.refused })
        assertEquals(true, loops.ask(HomeLoops(places)).known)
        assertEquals(places.size, read.ask(HardlinkTree(places, emptyList())).places.size)
    }
}
