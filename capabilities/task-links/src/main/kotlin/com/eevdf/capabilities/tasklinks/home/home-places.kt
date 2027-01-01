package com.eevdf.capabilities.tasklinks

/** Every task has exactly one home. */
internal object HomePlaces : PlaceKind {
    override fun places(tree: PlaceTree) = tree.homes.map { Spot(it.task, it.group, link = null) }
    override val holds = true
    override val ownVrt = true
    override val counts = true
}
