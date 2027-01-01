package com.eevdf.capabilities.tasklinks

/** A symlink only points: the task is not there, so the arrow keeps nothing on screen and has no VRT (rule 13). */
internal object SymlinkPlaces : PlaceKind {
    override fun places(tree: PlaceTree) = tree.links.filter { it.type == LinkType.SYMLINK }.map { Spot(it.task, it.group, it.id) }
    override val holds = false
    override val ownVrt = false
    override val counts = false
}
