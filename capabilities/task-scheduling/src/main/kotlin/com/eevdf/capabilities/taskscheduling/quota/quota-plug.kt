package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about a quota (7.98.0), and the only file of the `quota/` folder that they may use. Asked for each row that is drawn. */
object QuotaPlug {
    val READ = Socket<QuotaQuestion, QuotaAnswer>(Address("task-scheduling", "quota", "quota.read"), ifBroken = QuotaAnswer(QuotaState.UNKNOWN))
}

/** [limitSeconds] of run time per [periodSeconds]; 0 for no quota. [usedSeconds] were used as it was at [usedAt], 0 when nothing ran. */
class QuotaQuestion(val task: String, val limitSeconds: Long, val periodSeconds: Long, val usedAt: Long, val usedSeconds: Long, val nowMs: Long) {
    override fun toString() = "$task: $limitSeconds s per $periodSeconds s, used $usedSeconds s" + if (usedAt == 0L) "" else ", ${(nowMs - usedAt) / 1_000L} s ago"
}

/** [UNKNOWN]: the box did not answer. */
enum class QuotaState { NONE, NORMAL, NEARLY, OVER, UNKNOWN }

/** [percent]: of the quota used, or when it is over, of the time beyond it. [backInMs]: until it is no longer over; 0 when it is not. */
class QuotaAnswer(
    val state: QuotaState, val usedSeconds: Long = 0L, val leftSeconds: Long = 0L, val beyondSeconds: Long = 0L, val percent: Int = 0, val backInMs: Long = 0L,
) {
    override fun toString() = when (state) {
        QuotaState.NONE, QuotaState.UNKNOWN -> state.name.lowercase()
        QuotaState.OVER -> "over by $beyondSeconds s, back in ${backInMs / 1_000L} s"
        else -> "${state.name.lowercase()}, $leftSeconds s left, $percent %"
    }
}
