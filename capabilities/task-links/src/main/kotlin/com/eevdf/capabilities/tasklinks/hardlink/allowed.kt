package com.eevdf.capabilities.tasklinks

/** Rules 3 and 4 of docs/manual/LINK-RULES.md: a task is in a group only once, and a group is never inside itself. */
internal object Allowed {

    fun refused(task: String, groups: Collection<String>, places: List<TaskPlace>): Map<String, Refusal> {
        val inside = inside(task, places)
        val there = places.filter { it.task == task }.mapTo(HashSet()) { it.group }
        val out = HashMap<String, Refusal>()
        for (group in groups) {
            if (group in inside) out[group] = Refusal.INSIDE_ITSELF
            else if (group in there) out[group] = Refusal.ALREADY_THERE
        }
        return out
    }

    /** [task] and everything in it, at any depth, through homes and hardlinks. Ends also when the data has a loop already. */
    private fun inside(task: String, places: List<TaskPlace>): Set<String> {
        val content = places.groupBy({ it.group }, { it.task })
        val seen = hashSetOf(task)
        val open = ArrayDeque(listOf(task))
        while (open.isNotEmpty()) for (child in content[open.removeLast()].orEmpty()) if (seen.add(child)) open.add(child)
        return seen
    }
}
