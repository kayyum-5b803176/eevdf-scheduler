package com.eevdf.capabilities.tasklistscreen

import com.eevdf.capabilities.taskscheduling.FairnessAnswer
import com.eevdf.capabilities.taskscheduling.FairnessQuestion
import com.eevdf.capabilities.taskscheduling.ShareAnswer
import com.eevdf.capabilities.taskscheduling.ShareQuestion
import com.eevdf.capabilities.taskscheduling.SharesPlug
import com.eevdf.capabilities.taskscheduling.WeightAnswer
import com.eevdf.capabilities.taskscheduling.WeightQuestion
import com.eevdf.capabilities.taskscheduling.WeightsQuestion
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.scheduling.toSched
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node

/** Asks the shares box (7.98.7). The one place of this screen that is connected to it. */
class ShareAsker(net: CoreRouter) {
    private val port = net.port(Node("task-list-screen", "share-asker.kt"))
    private val share = port.connect(SharesPlug.SHARE)
    private val weight = port.connect(SharesPlug.WEIGHT)
    private val weights = port.connect(SharesPlug.WEIGHTS)
    private val fair = port.connect(SharesPlug.FAIRNESS)

    fun of(question: ShareQuestion): ShareAnswer = share.ask(question)
    fun of(tasks: List<Task>, grouped: Boolean): ShareAnswer = of(ShareQuestion(tasks.map { it.toSched() }, grouped))
    fun fairness(question: FairnessQuestion): FairnessAnswer = fair.ask(question)

    /** What pinning [percent] would mean for [taskId] (null: a new task). */
    fun pinning(percent: Double, parentId: String?, taskId: String?, tasks: List<Task>, fallback: Double): WeightAnswer =
        weight.ask(WeightQuestion(percent, parentId, taskId, tasks.map { it.toSched() }, fallback))

    /** The pinned tasks of [tasks] (with their home shown, `atHome`) whose weight must be saved anew. None when the box does not answer: the stored weights stay. */
    fun toSave(tasks: List<Task>): List<Task> {
        val changed = weights.ask(WeightsQuestion(tasks.map { it.toSched() })).changed
        return if (changed.isEmpty()) emptyList() else tasks.mapNotNull { task -> changed[task.id]?.let { task.copy(internalWeight = it) } }
    }
}
