package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.AccessRules
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.supervisor.Supervisor
import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same for every type of place. A new type is in here as soon as it is in `kinds.kt`, and the first two tests notice when it is not. */
class KindsTest {

    @Test fun `every folder of a type is in the list, started and declared`() {
        val top = generateSequence(File("").absoluteFile) { it.parentFile }.map { dir -> listOf(File(dir, "capabilities/task-links/src/main"), File(dir, "src/main")).firstOrNull { File(it, PATH).isDirectory } }.first { it != null }!!
        val folders = File(top, PATH).listFiles { f -> f.isDirectory }!!.map { it.name }.toSet() - "place"
        assertEquals("a folder is missing in kinds.kt", folders, KINDS.map { it.socket.address.switch }.toSet())
        val net = CoreRouter(Supervisor(), BusLog(), AccessRules.fromManifests(listOf(TaskLinksManifest)))
        LinksStart(net)
        for (door in KINDS) assertTrue("${door.socket.address} does not answer: links-start.kt", net.stranger().connect(door.socket).ask(PlaceTree(emptyList(), emptyList())).known)
        assertTrue("place/ may not ask every type: switchCalls in the manifest", net.stranger().connect(PlacePlug.READ).ask(PlaceTree(emptyList(), emptyList())).known)
    }

    @Test fun `every saved link is the place of one type`() {
        for (type in LinkType.values()) {
            val places = placesOf(listOf(TaskHome("a", null), TaskHome("b", null)), listOf(Link(type, "l", "a", "b"))).filter { it.link != null }
            assertEquals("$type", listOf(Triple("a", "b", "l")), places.map { Triple(it.task, it.group, it.link) })
        }
    }

    @Test fun `one type does not answer, and nobody says that these are all places`() {
        val net = CoreRouter(Supervisor(), BusLog())
        startHome(net); startHardlink(net); startPlace(net)
        assertEquals(false, net.stranger().connect(PlacePlug.READ).ask(PlaceTree(listOf(TaskHome("a", null)), emptyList())).known)
    }

    @Test fun `on 20 000 random trees every type follows the rules, the one of the tests too`() {
        val net = CoreRouter(Supervisor(), BusLog()); startWithFuse(net)
        val port = net.stranger()
        val kinds = Kinds(port, KINDS + FUSE); val shown = port.connect(PlacePlug.SHOWN); val path = port.connect(PlacePlug.PATH); val check = port.connect(PlacePlug.CHECK); val count = port.connect(PlacePlug.COUNT)
        val random = Random(1)
        repeat(20_000) {
            val size = 2 + random.nextInt(8)
            val names = listOf("late") + (1 until size).map { if (random.nextInt(3) == 0) "late-$it" else "t$it" }
            val groups = names.filter { !it.startsWith("late-") }
            fun above(at: Int) = groups.filter { names.indexOf(it) < at }
            val homes = names.mapIndexed { at, name -> TaskHome(name, above(at).takeIf { random.nextInt(3) > 0 && it.isNotEmpty() }?.let { it[random.nextInt(it.size)] }) }
            val links = (0 until random.nextInt(5)).map { n -> (1 + random.nextInt(size - 1)).let { at -> Link(LinkType.values()[random.nextInt(2)], "l$n", names[at], above(at).let { it[random.nextInt(it.size)] }) } }
            val tree = PlaceTree(homes, links)
            val places = kinds.places(tree)!!

            // Rule 6: who can be reached from the top list through awake groups is shown, whatever type of place leads there.
            val away = names.filter { random.nextInt(4) == 0 }.toSet()
            val content = places.filter { it.holds }.groupBy({ it.group }, { it.task })
            val seen = HashSet<String>()
            fun walk(group: String?) { for (task in content[group].orEmpty()) if (task !in away && seen.add(task)) walk(task) }
            walk(null)
            assertEquals(names.toSet() - seen, away + shown.ask(ShownQuestion(tree, away)).held)

            // Rule 8: the way up from a place begins with its own group.
            val starts = places.filter { it.group != null }
            path.ask(PathQuestion(tree, starts.map { PathStart(it.task, it.link) })).paths.forEachIndexed { n, way ->
                assertEquals(starts[n].group, way.groups.first())
                if (starts[n].link != null) assertEquals(true to 1, way.through to way.toLink)
            }

            // Rule 11: the number on a group is the rows under it.
            val inside = count.ask(ContentQuestion(tree, groups.toSet(), emptyMap())).inside
            fun rows(group: String): Int = places.filter { it.counts && it.group == group }.sumOf { 1 + if (it.task in groups) rows(it.task) else 0 }
            for (group in groups) assertEquals(rows(group), inside[PathStart(group, null)]?.let { it.groups + it.tasks } ?: 0)

            // Rule 4: a group that is allowed makes no loop.
            val task = names[random.nextInt(size)]
            val refused = check.ask(PlaceCheck(task, names, moves = false, tree)).refused
            for (group in names) if (group !in refused) assertTrue("$task in $group", task !in up(group, places))
        }
    }

    /** [from] and every group it is in, through every real place. */
    private fun up(from: String, places: List<Place>): Set<String> {
        val seen = hashSetOf(from); val open = ArrayDeque(listOf(from))
        while (open.isNotEmpty()) { val at = open.removeLast(); for (place in places) if (place.holds && place.task == at && place.group != null && seen.add(place.group)) open.add(place.group) }
        return seen
    }

    private companion object { const val PATH = "kotlin/com/eevdf/capabilities/tasklinks" }
}
