package com.eevdf.capabilities.tasklinks

import com.eevdf.capabilities.logicgate.GateInput
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** The switch of the `place/` folder (7.98.23): the only way in, for every other capability. It asks the types, one door each. */
internal fun startPlace(net: CoreRouter, types: List<KindDoor> = KINDS) {
    val kinds = Kinds(net.port(Node("task-links", "place", "place-switch.kt")), types)
    net.answer(PlacePlug.READ, "place-switch.kt") { q -> kinds.places(q)?.let { PlaceAnswer(true, Places.shown(q.homes, it)) } ?: PlacePlug.READ.ifBroken }
    net.answer(PlacePlug.PATH, "place-switch.kt") { q -> kinds.places(q.tree)?.let { PathAnswer(true, Path.above(it, q.starts)) } ?: PlacePlug.PATH.ifBroken }
    net.answer(PlacePlug.SHOWN, "place-switch.kt") { q -> kinds.places(q.tree)?.let { ShownAnswer(true, Shown.held(it, q.away)) } ?: PlacePlug.SHOWN.ifBroken }
    net.answer(PlacePlug.COUNT, "place-switch.kt") { q -> kinds.places(q.tree)?.let { ContentAnswer(true, Count.inside(Places.shown(q.tree.homes, it), q.groups, q.hidden)) } ?: PlacePlug.COUNT.ifBroken }
    net.answer(PlacePlug.GIVE, "place-switch.kt") { q -> GateInput(true, Shown.held(q.items.map { Place(it.id, it.parent, it.link, it.holds, ownVrt = true, counts = true) }, q.said)) }
    net.answer(PlacePlug.CHECK, "place-switch.kt") { q -> kinds.places(q.tree)?.let { PlaceCheckAnswer(true, Allowed.refused(q.task, q.groups, q.moves, it)) } ?: PlacePlug.CHECK.ifBroken }
    net.answer(PlacePlug.SELECT, "place-switch.kt") { q -> LoopAnswer(true, Loops.toTopList(q.homes)) }
}
