package com.eevdf.capabilities.tasklinks

/** Where each task is shown: a home and a hardlink are both a place (docs/manual/LINK-RULES.md). */
internal object Places {

    /** The homes, and after them the hardlinks of these tasks. A hardlink of a task that is not in the list shows nothing. */
    fun shown(homes: List<TaskPlace>, hardlinks: List<Hardlink>): List<ShownPlace> {
        val here = homes.mapTo(HashSet()) { it.task }
        return homes.map { ShownPlace(it.task, it.group, null) } + hardlinks.filter { it.task in here }.map { ShownPlace(it.task, it.group, it.id) }
    }
}
