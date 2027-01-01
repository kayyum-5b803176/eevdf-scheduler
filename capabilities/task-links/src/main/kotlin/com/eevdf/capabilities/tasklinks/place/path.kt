package com.eevdf.capabilities.tasklinks

/** Rule 8 of docs/manual/LINK-RULES.md: the groups above a place, all the way up. */
internal object Path {

    /**
     * From each start upwards. At the task that the link of the start shows, the way goes on in the group of that link; everywhere else, also above
     * it, by the home. A link that is not there any more: by the home. Ends also when the data has a loop.
     */
    fun above(places: List<Place>, starts: List<PathStart>): List<GroupPath> {
        val homeOf = HashMap<String, String?>()
        val links = HashMap<String, Place>()
        for (place in places) if (place.link == null) homeOf[place.task] = place.group else links[place.link] = place
        return starts.map { start ->
            val link = start.link?.let { links[it] }
            val groups = LinkedHashSet<String>()
            var at = start.task
            var through = false
            var toLink = 0
            var toTop = false
            while (true) {
                val here = link != null && at == link.task
                val up = if (here) link!!.group else homeOf[at]
                if (here) through = true
                if (up == null) { toTop = here || at in homeOf; if (here) toLink = groups.size; break }
                if (up == start.task || !groups.add(up)) break
                if (here) toLink = groups.size
                at = up
            }
            GroupPath(groups.toList(), toTop, through, toLink)
        }
    }
}
