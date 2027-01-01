package com.eevdf.capabilities.tasklinks

/** A hardlink is as good as a home: the task is really there, with a VRT of its own. */
internal object HardlinkPlaces : PlaceKind {
    override fun places(tree: PlaceTree) = tree.links.filter { it.type == LinkType.HARDLINK }.map { Spot(it.task, it.group, it.id) }
    override val holds = true
    override val ownVrt = true
    override val counts = true
}
