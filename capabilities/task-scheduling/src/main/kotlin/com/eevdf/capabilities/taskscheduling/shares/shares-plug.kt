package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about shares of the time (7.98.7), and the only file of the `shares/` folder that they may use. */
object SharesPlug {
    /** Which part of the time each task gets. */
    val SHARE = Socket<ShareQuestion, ShareAnswer>(Address("task-scheduling", "shares", "share.read"), ifBroken = ShareAnswer(false, emptyMap()))

    /** The weight that one task needs for a pinned share. For the edit page. */
    val WEIGHT = Socket<WeightQuestion, WeightAnswer>(Address("task-scheduling", "shares", "weight.read"), ifBroken = WeightAnswer(false, 0.0, 0.0))

    /** The weights of all pinned tasks, after something about the others changed. For who stores them. */
    val WEIGHTS = Socket<WeightsQuestion, WeightsAnswer>(Address("task-scheduling", "shares", "weight.count"), ifBroken = WeightsAnswer(false, emptyMap()))

    /** How equal the tasks are treated. */
    val FAIRNESS = Socket<FairnessQuestion, FairnessAnswer>(Address("task-scheduling", "shares", "fairness.read"), ifBroken = FairnessAnswer(false, 0.0))
}

/** [grouped]: each list (the top one, and the inside of each group) is a whole of its own; else all tasks are one list. */
class ShareQuestion(val tasks: List<SchedTask>, val grouped: Boolean) {
    override fun toString() = "${tasks.size} tasks"
}

/** [percent] by task, 0 to 100. Not [known]: the box did not answer. */
class ShareAnswer(val known: Boolean, val percent: Map<String, Double>) {
    /** Null when it is not known; 0 for a task that is not in the list. */
    fun of(id: String): Double? = if (known) percent[id] ?: 0.0 else null

    override fun toString() = if (known) "${percent.size} shares" else "unknown"
}

/** [taskId] (null: a new one) wants [share] percent of the list [parentId]. [fallback]: its weight when it is alone there. */
class WeightQuestion(val share: Double, val parentId: String?, val taskId: String?, val tasks: List<SchedTask>, val fallback: Double) {
    override fun toString() = "$share %, ${tasks.size} tasks"
}

/** [pinnedByOthers]: the percent that the others in that list have pinned already. */
class WeightAnswer(val known: Boolean, val weight: Double, val pinnedByOthers: Double) {
    override fun toString() = if (known) "weight ${"%.2f".format(weight)}, others $pinnedByOthers %" else "unknown"
}

class WeightsQuestion(val tasks: List<SchedTask>) {
    override fun toString() = "${tasks.size} tasks"
}

/** [changed]: the new weight of each pinned task whose weight is not right any more. */
class WeightsAnswer(val known: Boolean, val changed: Map<String, Double>) {
    override fun toString() = if (known) "${changed.size} changed" else "unknown"
}

class FairnessQuestion(val tasks: List<SchedTask>, val grouped: Boolean) {
    override fun toString() = "${tasks.size} tasks"
}

/** [score]: 1 when all had the same. */
class FairnessAnswer(val known: Boolean, val score: Double) {
    override fun toString() = if (known) "%.2f".format(score) else "unknown"
}
