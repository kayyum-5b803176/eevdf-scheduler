package com.eevdf.capabilities.taskstorage

import com.eevdf.capabilities.taskscheduling.FairPlug
import com.eevdf.capabilities.taskscheduling.LagQuestion
import com.eevdf.capabilities.taskscheduling.LeaveQuestion
import com.eevdf.capabilities.taskscheduling.PlaceQuestion
import com.eevdf.capabilities.taskstorage.scheduling.toSched
import com.eevdf.kernel.network.Port

/** Asks the fair box (7.98.8). Null or false: it did not answer, and then nothing that follows from it is stored. */
internal class FairAsker(port: Port) {
    private val lag = port.connect(FairPlug.LAG)
    private val place = port.connect(FairPlug.PLACE)
    private val leave = port.connect(FairPlug.LEAVE)

    /** Writes lag, eligible time and virtual deadline into the objects. False: they are as they were. */
    fun recalculate(tasks: List<Task>): Boolean {
        val answer = lag.ask(LagQuestion(tasks.map { it.toSched() }))
        for (task in tasks) answer.line[task.id]?.let { task.lag = it.lag; task.eligibleTime = it.eligibleTime; task.virtualDeadline = it.virtualDeadline }
        return answer.known
    }

    /** The VRT at which a brand-new [task] starts: the average of its list, so that it does not starve the others. */
    fun startOf(task: Task, existing: List<Task>): Double? = ask(task, existing, null)

    /** The VRT at which [task] comes back among its awake [siblings] with the [savedLag] that it left with. */
    fun wakeOf(task: Task, savedLag: Double, siblings: List<Task>): Double? = ask(task, siblings, savedLag)

    /** The lag that [task] takes along when it leaves its awake [siblings]; at most one slice. */
    fun lagOf(task: Task, siblings: List<Task>): Double? =
        leave.ask(LeaveQuestion(task.toSched(), siblings.map { it.toSched() })).let { if (it.known) it.lag else null }

    private fun ask(task: Task, siblings: List<Task>, savedLag: Double?): Double? =
        place.ask(PlaceQuestion(task.toSched(), siblings.map { it.toSched() }, savedLag)).let { if (it.known) it.vruntime else null }
}
