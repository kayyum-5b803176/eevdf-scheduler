package com.eevdf.capabilities.taskscheduling

import java.util.Calendar

/** A moment as the clock on the wall shows it. [day]: 0 = Sunday … 6 = Saturday; [second]: since midnight. */
internal class WallClock(val day: Int, val second: Long) {
    val dayBefore: Int get() = (day + 6) % 7

    companion object {
        /** [nowMs] in the time zone of the phone. */
        fun at(nowMs: Long): WallClock {
            val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
            return WallClock(
                day = cal.get(Calendar.DAY_OF_WEEK) - 1,
                second = cal.get(Calendar.HOUR_OF_DAY) * 3_600L + cal.get(Calendar.MINUTE) * 60L + cal.get(Calendar.SECOND),
            )
        }
    }
}
