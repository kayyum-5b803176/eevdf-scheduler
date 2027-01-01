package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.eventbus.BusLog
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Port
import com.eevdf.kernel.supervisor.Supervisor

/** The places of all real types, without the network. */
internal fun placesOf(homes: List<TaskHome>, links: List<Link> = emptyList()): List<Place> {
    val net = CoreRouter(Supervisor(), BusLog()); LinksStart(net)
    return Kinds(net.stranger(), KINDS).places(PlaceTree(homes, links))!!
}

internal fun hardlink(id: String, task: String, group: String) = Link(LinkType.HARDLINK, id, task, group)
internal fun symlink(id: String, task: String, group: String) = Link(LinkType.SYMLINK, id, task, group)

internal fun CoreRouter.stranger(): Port = port(Node("task-links", "x.kt"))

/**
 * A type that only the tests know: the group "late" shows every task whose name begins with "late-", found by a rule and saved nowhere. It is as
 * strange as a new type may be, and no feature is told about it.
 */
internal val FUSE = KindDoor(Address("task-links", "fuse", "fuse.read"))

private object FusePlaces : PlaceKind {
    override fun places(tree: PlaceTree) = tree.homes.filter { it.task.startsWith("late-") && it.group != "late" }.map { Spot(it.task, "late", "fuse:" + it.task) }
    override val holds = true
    override val ownVrt = false
    override val counts = true
}

/** The whole box with one type more. */
internal fun startWithFuse(net: CoreRouter) {
    startHome(net); startHardlink(net); startSymlink(net)
    net.answerKind(FUSE, "fuse-switch.kt", FusePlaces)
    startPlace(net, KINDS + FUSE)
}
