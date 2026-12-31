package com.eevdf.capabilities.taskscheduling

/**
 * One move of a place's VRT that is not a run: a new task, a wake, a slot, a hardlink, another weight. [weight] counts from here on. The
 * one that [begins] is where the place got its first VRT; a run that ended before it does not count.
 */
data class VrtMove(val at: Long, val shift: Double, val weight: Double, val begins: Boolean = false)

/**
 * What a task has run, in its own time: the seconds of its runs, each divided by the weight at its end, and the moves in between. The only
 * place of this rule (7.97.0). Pure: the same runs and moves give the same VRT on every device, whatever the order they arrived in.
 */
object VrtRule {

    /** The VRT now, or null when the place never got a first one. Of several first ones the earliest counts. */
    fun now(runs: List<RunEnd>, moves: List<VrtMove>): Double? {
        val begin = moves.filter { it.begins }.minByOrNull { it.at } ?: return null
        val known = moves.filter { it === begin || (!it.begins && it.at >= begin.at) }.sortedWith(ORDER)
        val seconds = LongArray(known.size)   // run with the weight of each move
        for (run in runs) if (run.endAt > begin.at) seconds[known.indexOfLast { it.at < run.endAt }.coerceAtLeast(0)] += run.seconds
        var vrt = 0.0
        known.forEachIndexed { i, move -> vrt += move.shift + (if (move.weight > 0) seconds[i] / move.weight else 0.0) }
        return vrt
    }

    private val ORDER = compareBy<VrtMove>({ !it.begins }, { it.at }, { it.shift }, { it.weight })
}
