package com.eevdf.capabilities.tasklinks

/**
 * Finds groups whose homes are inside each other. [Allowed] lets nobody make one, but two phones can: each moves one group into the other, and
 * after the sync both are true.
 */
internal object Loops {

    /** One task of each loop: the one with the lowest id, so that every device takes the same. */
    fun toTopList(homes: List<TaskPlace>): List<String> {
        val homeOf = homes.associate { it.task to it.group }
        val done = HashSet<String>()
        val out = ArrayList<String>()
        for (task in homeOf.keys) {
            val way = LinkedHashSet<String>()
            var at: String? = task
            while (at != null && at !in done && way.add(at)) at = homeOf[at]
            // Came back to a task of this same way: from there on it is a loop.
            if (at != null && at !in done) out += way.toList().let { it.subList(it.indexOf(at), it.size) }.min()
            done += way
        }
        return out
    }
}
