package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about a realtime window (7.98.6), and the only file of the `realtime/` folder that they may use. */
object RealtimePlug {
    /** Is the window open now, and when does that change? */
    val READ = Socket<RealtimeQuestion, RealtimeAnswer>(Address("task-scheduling", "realtime", "realtime.read"), ifBroken = RealtimeAnswer(RealtimeState.UNKNOWN))
}

/** The days on which a window opens, added up. */
object RealtimeDays {
    const val SUN = 1 shl 0
    const val MON = 1 shl 1
    const val TUE = 1 shl 2
    const val WED = 1 shl 3
    const val THU = 1 shl 4
    const val FRI = 1 shl 5
    const val SAT = 1 shl 6
    const val ALL = 0b1111111
}

/** A window opens on each of [days] ([RealtimeDays], 0: there is none), at [opensAtSecond] of the day, for [lengthSeconds]. It may go on after midnight. */
class RealtimeQuestion(val task: String, val days: Int, val opensAtSecond: Long, val lengthSeconds: Long, val nowMs: Long) {
    override fun toString() = if (days == 0) "$task: no window" else "$task: $lengthSeconds s from ${opensAtSecond / 3_600L}:${"%02d".format(opensAtSecond / 60L % 60L)}"
}

/** [UNKNOWN]: the box did not answer; an alarm that is set must stay. */
enum class RealtimeState { NONE, OPEN, CLOSED, UNKNOWN }

/** [closesInMs]: 0 when it is not open. [opensInMs]: 0 when it is open, [Long.MAX_VALUE] when it never opens. */
class RealtimeAnswer(val state: RealtimeState, val closesInMs: Long = 0L, val opensInMs: Long = Long.MAX_VALUE) {
    override fun toString() = when (state) {
        RealtimeState.OPEN   -> "open, closes in ${closesInMs / 1_000L} s"
        RealtimeState.CLOSED -> if (opensInMs == Long.MAX_VALUE) "never opens" else "opens in ${opensInMs / 1_000L} s"
        else                 -> state.name.lowercase()
    }
}
