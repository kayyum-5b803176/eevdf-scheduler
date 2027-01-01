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
    private val homes = listOf(TaskHome("work", null), TaskHome("evening", null), TaskHome("other", null), TaskHome("math", "work"), TaskHome("x", "math"))
    private val tree = PlaceTree(homes, listOf(hardlink("h", "math", "evening"), symlink("s", "x", "other")))
    private val groups = listOf("work", "evening", "other", "math")

    private fun refused(task: String, moves: Boolean = false, tree: PlaceTree = this.tree) = Allowed.refused(task, groups, moves, placesOf(tree.homes, tree.links))

    @Test fun `a group may not go into itself or into what is in it`() =
        assertEquals(mapOf("work" to Refusal.INSIDE_ITSELF, "math" to Refusal.INSIDE_ITSELF), refused("work"))

    @Test fun `a hardlink counts as being in it`() =
        assertEquals(mapOf("evening" to Refusal.INSIDE_ITSELF, "math" to Refusal.INSIDE_ITSELF), refused("evening"))

    @Test fun `once in a group is enough, as home or as hardlink`() =
        assertEquals(mapOf("work" to Refusal.ALREADY_THERE, "evening" to Refusal.ALREADY_THERE, "math" to Refusal.INSIDE_ITSELF), refused("math"))

    @Test fun `a task may go into every other group`() = assertEquals(mapOf("math" to Refusal.ALREADY_THERE), refused("x"))

    @Test fun `it ends when the data has a loop`() {
        val loop = PlaceTree(listOf(TaskHome("work", "math"), TaskHome("math", "work")), emptyList())
        assertEquals(mapOf("work" to Refusal.INSIDE_ITSELF, "math" to Refusal.INSIDE_ITSELF), refused("work", tree = loop))
        assertEquals(mapOf("other" to Refusal.INSIDE_ITSELF), refused("other", tree = loop))
    }

    @Test fun `a task that moves leaves its home, not its hardlinks`() =
        assertEquals(mapOf("evening" to Refusal.ALREADY_THERE, "math" to Refusal.INSIDE_ITSELF), refused("math", moves = true))

    @Test fun `it answers through its sockets, and without the box says that it does not know`() {
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskLinksManifest)))
        val port = net.port(Node("task-links", "x.kt"))
        val check = port.connect(PlacePlug.CHECK); val loops = port.connect(PlacePlug.SELECT); val read = port.connect(PlacePlug.READ); val path = port.connect(PlacePlug.PATH); val shown = port.connect(PlacePlug.SHOWN)
        fun known() = listOf(check.ask(PlaceCheck("x", groups, false, tree)).known, loops.ask(HomeLoops(homes)).known, read.ask(tree).known, path.ask(PathQuestion(tree, emptyList())).known, shown.ask(ShownQuestion(tree, setOf("math"))).known)
        assertEquals(List(5) { false }, known())
        LinksStart(net)
        assertEquals(List(5) { true }, known())
        assertEquals(mapOf("math" to Refusal.ALREADY_THERE), check.ask(PlaceCheck("x", groups, false, tree)).refused)
        assertEquals(7, read.ask(tree).places.size)
        assertEquals(listOf("math", "work"), path.ask(PathQuestion(tree, listOf(PathStart("x", null)))).paths.single().groups)
        assertEquals(setOf("x"), shown.ask(ShownQuestion(tree, setOf("math"))).held)
    }
}
