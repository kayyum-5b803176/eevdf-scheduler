package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about a deadline budget (7.98.2), and the only file of the `deadline/` folder that they may use. */
object DeadlinePlug {
    /** What is left now, and when the periods change. */
    val READ = Socket<DeadlineQuestion, DeadlineAnswer>(Address("task-scheduling", "deadline", "deadline.read"), ifBroken = DeadlineAnswer(DeadlineState.UNKNOWN))

    /** What is used after the last of many runs. For who stores it. */
    val COUNT = Socket<DeadlineRuns, DeadlineUse>(Address("task-scheduling", "deadline", "deadline.count"), ifBroken = DeadlineUse(known = false, periodStart = 0L, seconds = 0L))
}

/**
 * [budgetSeconds] of run time, to be done [deadlineSeconds] after a period starts; 0 in one of them for no deadline. [periodSeconds] 0: as long as
 * the deadline. [periodStart] 0: no period was opened yet. [usedSeconds] of the budget were used in that period.
 */
class DeadlineQuestion(
    val task: String, val budgetSeconds: Long, val deadlineSeconds: Long, val periodSeconds: Long, val periodStart: Long, val usedSeconds: Long, val nowMs: Long,
) {
    override fun toString() = "$task: $budgetSeconds s in $deadlineSeconds s, used $usedSeconds s" + if (periodStart == 0L) "" else ", period since ${(nowMs - periodStart) / 1_000L} s"
}

/** [ACTIVE]: there is budget left, first in line. [UNKNOWN]: the box did not answer; an alarm that is set must stay. */
enum class DeadlineState { NONE, ACTIVE, SPENT, UNKNOWN }

/** [newPeriodInSeconds]: until the stored period is over, 0 when it is. [deadlineAt]: when it should be done in this period. [nextPeriodAt]: 0 when none was opened yet. */
class DeadlineAnswer(
    val state: DeadlineState, val leftSeconds: Long = 0L, val newPeriodInSeconds: Long = 0L, val deadlineAt: Long = Long.MAX_VALUE, val nextPeriodAt: Long = 0L,
) {
    override fun toString() = when (state) {
        DeadlineState.NONE, DeadlineState.UNKNOWN -> state.name.lowercase()
        else -> "${state.name.lowercase()}, $leftSeconds s left, new period in $newPeriodInSeconds s"
    }
}

/** [runs]: oldest first. [periodStart] 0: no period was opened yet. */
class DeadlineRuns(val task: String, val runs: List<RunEnd>, val budgetSeconds: Long, val deadlineSeconds: Long, val periodSeconds: Long, val periodStart: Long) {
    override fun toString() = "$task: ${runs.size} runs, $budgetSeconds s in $deadlineSeconds s"
}

/** [seconds] used in the period that began at [periodStart]. Not [known]: the box did not answer, so nothing may be stored. */
class DeadlineUse(val known: Boolean, val periodStart: Long, val seconds: Long) {
    override fun toString() = if (known) "$seconds s used" else "unknown"
}
