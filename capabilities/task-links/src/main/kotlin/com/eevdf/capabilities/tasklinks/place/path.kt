package com.eevdf.capabilities.tasklinks

/** Rule 8 of docs/manual/LINK-RULES.md: the groups above a place, all the way up. */
internal object Path {

    /**
     * From each start upwards. At a task that a link of the start shows, the way goes on in the group of that link; everywhere else, also above
     * them, by the home. A link that is not there any more: by the home. Ends also when the data has a loop.
     */
    fun above(places: List<Place>, starts: List<PathStart>): List<GroupPath> {
        val homeOf = HashMap<String, String?>()
        val links = HashMap<String, Place>()
        for (place in places) if (place.link == null) homeOf[place.task] = place.group else links[place.link] = place
        return starts.map { start ->
            val wanted = Way.links(start.link)
            val left = wanted.mapNotNullTo(ArrayList()) { links[it] }
            val groups = LinkedHashSet<String>()
            var at = start.task
            var used = 0
            var toLink = 0
            var toTop = false
            while (true) {
                val here = left.indexOfFirst { it.task == at }
                val up = if (here >= 0) left[here].group else homeOf[at]
                if (here >= 0) { used++; left.subList(0, here + 1).clear() }
                if (up == null) { toTop = here >= 0 || at in homeOf; if (here >= 0) toLink = groups.size; break }
                if (up == start.task || !groups.add(up)) break
                if (here >= 0) toLink = groups.size
                at = up
            }
            GroupPath(groups.toList(), toTop, through = used > 0 && used == wanted.size, toLink)
        }
    }
}
