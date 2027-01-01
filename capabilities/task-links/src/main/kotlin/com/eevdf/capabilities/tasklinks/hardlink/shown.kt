package com.eevdf.capabilities.tasklinks

/** Rule 6 of docs/manual/LINK-RULES.md: each place follows its own group. */
internal object Shown {

    /**
     * The tasks of which no place is shown because of the groups they are in: each of their places is in a group that is [away] or is itself in
     * this answer. One place in a group that is shown is enough to be shown. A home in a group that is not in the question hides nothing; a
     * hardlink in one shows nothing.
     */
    fun held(homes: List<TaskPlace>, hardlinks: List<Hardlink>, away: Set<String>): Set<String> {
        if (away.isEmpty()) return emptySet()
        val here = homes.mapTo(HashSet()) { it.task }
        val places = homes + hardlinks.filter { it.group in here && it.task in here }.map { TaskPlace(it.task, it.group) }
        val left = HashMap<String, Int>()                          // places of each task that are still shown
        for (place in places) left.merge(place.task, 1, Int::plus)
        val content = places.groupBy({ it.group }, { it.task })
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
