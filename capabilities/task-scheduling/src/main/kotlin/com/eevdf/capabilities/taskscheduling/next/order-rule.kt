package com.eevdf.capabilities.taskscheduling

/** Where an entry of a list stands, best first. An entry is a task, or a group with everything in it. */
enum class Tier { DEADLINE, REALTIME, FAIR, OVER_QUOTA }

/**
 * What the order needs to know about one entry. [urgency] is for [Tier.DEADLINE] and [Tier.REALTIME], smaller first; the other two go by
 * [vruntime], [weight] and [sliceSeconds].
 */
data class Standing(val tier: Tier, val urgency: Double, val vruntime: Double, val weight: Double, val sliceSeconds: Long)

/**
 * The one order of the app (7.96.0): the Schedule tab shows it, and Next and Auto follow what is shown. Each list (the top one, and the
 * inside of each group) is put in order by itself.
 *
 * Deadline goes before realtime, realtime before fair. Fair is EEVDF: whoever is not ahead of the average of the list comes first, by
 * the earliest virtual deadline; then those that are ahead, the least ahead first. What is over its quota, if the person wants that at the
 * end, has a list of its own there, in the same way.
 */
object OrderRule {

    fun <T> order(entries: List<T>, standing: (T) -> Standing): List<T> {
        val tiers = entries.map { it to standing(it) }.groupBy { it.second.tier }
        return Tier.values().flatMap { tier ->
            val here = tiers[tier].orEmpty()
            when (tier) {
                Tier.DEADLINE, Tier.REALTIME -> here.sortedBy { it.second.urgency }
                Tier.FAIR, Tier.OVER_QUOTA   -> fair(here)
            }
        }.map { it.first }
    }

    private fun <T> fair(here: List<Pair<T, Standing>>): List<Pair<T, Standing>> {
        val average = EevdfScheduler.average(here.map { it.second.vruntime to it.second.weight })
        // Equal is not ahead; a sum of fractions may miss "equal" by a hair.
        val (due, ahead) = here.partition { it.second.vruntime <= average + 1e-9 * maxOf(1.0, kotlin.math.abs(average)) }
        return due.sortedBy { (_, s) -> EevdfScheduler.virtualDeadline(s.vruntime, s.sliceSeconds, s.weight) } + ahead.sortedBy { it.second.vruntime }
    }
}
