package com.eevdf.capabilities.tasklinks

/** Rule 8 of docs/manual/LINK-RULES.md: the groups above a place, all the way up. */
internal object Path {

    /**
     * From each start upwards. At the task that the hardlink of the start shows, the way goes on in the group of that hardlink; everywhere else, also
     * above it, by the home. A hardlink that is not there any more: by the home. Ends also when the data has a loop.
     */
    fun above(homes: List<TaskPlace>, hardlinks: List<Hardlink>, starts: List<PathStart>): List<GroupPath> {
        val homeOf = homes.associate { it.task to it.group }
        val links = hardlinks.associateBy { it.id }
        return starts.map { start ->
            val link = start.hardlink?.let { links[it] }
            val groups = LinkedHashSet<String>()
            var at = start.task
            var through = false
            var toTop = false
            while (true) {
                val up = if (link != null && at == link.task) { through = true; link.group } else homeOf[at]
                if (up == null) { toTop = at in homeOf; break }
                if (up == start.task || !groups.add(up)) break
                at = up
            }
            GroupPath(groups.toList(), toTop, through)
        }
    }
}
