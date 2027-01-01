package com.eevdf.capabilities.tasklinks

/** Where each task is shown (docs/manual/LINK-RULES.md). */
internal object Places {

    /** The places of the tasks that are in the list. A link of a task that is not shows nothing. */
    fun shown(homes: List<TaskHome>, places: List<Place>): List<Place> {
        val here = homes.mapTo(HashSet()) { it.task }
        return places.filter { it.task in here }
    }
}
