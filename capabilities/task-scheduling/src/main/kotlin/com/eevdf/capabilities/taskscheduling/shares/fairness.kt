package com.eevdf.capabilities.taskscheduling

/** How equal the tasks are treated: Jain's fairness index over their virtual runtimes. */
internal object Fairness {

    /** Jain's fairness index over a vruntime list: J = (Σv)² / (n·Σv²). 1.0 = perfectly fair. */
    fun fairness(tasks: List<SchedTask>): Double = jain(tasks.filter { !it.isCompleted }.map { it.vruntime })

    private fun jain(vrts: List<Double>): Double {
        if (vrts.size < 2) return 1.0
        val n = vrts.size.toDouble()
        val sum = vrts.sum()
        val sumSq = vrts.sumOf { it * it }
        return if (sumSq == 0.0) 1.0 else (sum * sum) / (n * sumSq)
    }

    /** The same through the tree of groups: each group counts as one in its list, with the average of what is in it. */
    fun grouped(tasks: List<SchedTask>): Double {
        val active = tasks.filter { !it.isCompleted }
        return aggregate(active, active.filter { it.parentId == null }).third
    }

    // ── group-aware aggregation (weight, average and fairness of one list) ──
    private fun aggregate(all: List<SchedTask>, siblings: List<SchedTask>): Triple<Double, Double, Double> {
        if (siblings.isEmpty()) return Triple(0.0, 0.0, 1.0)
        val weights = mutableListOf<Double>(); val vrts = mutableListOf<Double>()
        for (s in siblings) {
            if (!s.isGroup) { if (s.weight > 0.0) { weights += s.weight; vrts += s.vruntime } }
            else {
                val children = all.filter { it.parentId == s.id }
                if (children.isNotEmpty()) {
                    val (cw, cv, _) = aggregate(all, children)
                    if (cw > 0.0) { weights += cw; vrts += cv }
                }
            }
        }
        if (weights.isEmpty()) return Triple(0.0, 0.0, 1.0)
        val tw = weights.sum()
        val avg = if (tw > 0.0) weights.zip(vrts).sumOf { (a, b) -> a * b } / tw else 0.0
        val fair = if (vrts.size < 2) 1.0 else {
            val sum = vrts.sum(); val sq = vrts.sumOf { it * it }
            if (sq == 0.0) 1.0 else (sum * sum) / (vrts.size * sq)
        }
        return Triple(tw, avg, fair)
    }
}
