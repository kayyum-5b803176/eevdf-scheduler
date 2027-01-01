package com.eevdf.capabilities.tasklinks

/** Rule 6 of docs/manual/LINK-RULES.md: each place follows its own group. */
internal object Shown {

    /**
     * The tasks of which no place is shown because of the groups they are in: each place that [Place.holds] them is in a group that is [away] or is
     * itself in this answer. One such place in a group that is shown is enough to be shown. A home in a group that is not in the question hides
     * nothing; a link in one shows nothing.
     */
    fun held(places: List<Place>, away: Set<String>): Set<String> {
        if (away.isEmpty()) return emptySet()
        val here = places.mapNotNullTo(HashSet()) { if (it.link == null) it.task else null }
        val real = places.filter { it.holds && (it.link == null || (it.task in here && (it.group == null || it.group in here))) }
        val left = HashMap<String, Int>()                          // places of each task that are still shown
        for (place in real) left.merge(place.task, 1, Int::plus)
        val content = real.groupBy({ it.group }, { it.task })
        val held = HashSet<String>()
        val open = ArrayDeque(away)
        while (open.isNotEmpty()) for (task in content[open.removeLast()].orEmpty()) {
            val now = left.getValue(task) - 1
            left[task] = now
            if (now == 0 && held.add(task) && task !in away) open.add(task)
        }
        return held
    }
}
