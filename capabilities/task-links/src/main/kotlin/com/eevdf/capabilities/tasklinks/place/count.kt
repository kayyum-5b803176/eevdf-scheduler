package com.eevdf.capabilities.tasklinks

/** Rule 11 of docs/manual/LINK-RULES.md: the number on a group is what is seen when it is opened. */
internal object Count {

    /**
     * What is inside every task that has something inside, for each way it is seen: the key is the task and the link it is seen through, its own or
     * that of a group above it, as in [PathStart]. What that link hides is not counted, and nothing that is in it.
     *
     * A task that is no group counts as one, also when it has something inside; its own number is there all the same.
     */
    fun inside(places: List<Place>, groups: Set<String>, hidden: Map<String, Set<String>>): Map<PathStart, Content> {
        val inside = places.filter { it.counts }.groupBy { it.group }
        val known = HashMap<PathStart, Content>()
        val open = HashSet<PathStart>()
        fun count(at: PathStart): Content {
            known[at]?.let { return it }
            val content = inside[at.task]
            if (content == null || !open.add(at)) return NOTHING        // a loop ends here
            val off = hidden[at.link].orEmpty()
            var group = 0
            var task = 0
            for (place in content) if ((place.link ?: place.task) !in off) {
                val below = count(PathStart(place.task, place.link ?: at.link))
                if (place.task in groups) { group += 1 + below.groups; task += below.tasks } else task++
            }
            return Content(group, task).also { known[at] = it }
        }
        for (place in places) if (place.counts) count(PathStart(place.task, place.link))
        return known
    }

    private val NOTHING = Content(0, 0)
}
