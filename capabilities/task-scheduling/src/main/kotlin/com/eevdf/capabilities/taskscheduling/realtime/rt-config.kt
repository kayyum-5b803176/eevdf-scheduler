package com.eevdf.capabilities.taskscheduling

/**
 * SCHED_FIFO / SCHED_RR configuration and window rules.
 *
 * Ported clean from the reference `RtScheduler` + `Task` RT getters. Kept: the
 * real midnight-crossing window logic and the activation/deactivation math.
 * Dropped: the `Calendar`/`System.currentTimeMillis()` coupling — the current
 * wall-clock day/second are passed in explicitly (see WallClock).
 */
data class RtConfig(
    val priority: Int = 50,
    val policy: Policy = Policy.RR,
    /** Bit 0 = Sunday … bit 6 = Saturday. */
    val activeDaysMask: Int = 0,
    val activationHour: Int = 0,
    val activationMinute: Int = 0,
    val activationSecond: Int = 0,
    val sliceTimeoutSeconds: Long = 0L,
) {
    enum class Policy { FIFO, RR }

    companion object {
        const val DAY_SUN = 1 shl 0
        const val DAY_MON = 1 shl 1
        const val DAY_TUE = 1 shl 2
        const val DAY_WED = 1 shl 3
        const val DAY_THU = 1 shl 4
        const val DAY_FRI = 1 shl 5
        const val DAY_SAT = 1 shl 6
        const val DAY_ALL = 0b1111111
    }

    val isConfigured: Boolean get() = activeDaysMask != 0 && sliceTimeoutSeconds > 0L

    val activationSecondOfDay: Long
        get() = activationHour * 3_600L + activationMinute * 60L + activationSecond

    private fun dayActive(dayIndex: Int): Boolean = (activeDaysMask shr dayIndex) and 1 != 0

    /**
     * True when the current moment falls inside the activation window. Handles
     * windows that cross midnight by also honoring the previous day's bit.
     *
     * @param dayIndex   0 = Sunday … 6 = Saturday
     * @param secondOfDay 0 … 86399
     * @param prevDayIndex day index for the day before [dayIndex]
     */
    fun isWindowActive(dayIndex: Int, secondOfDay: Long, prevDayIndex: Int): Boolean {
        if (!isConfigured) return false
        val windowEnd = activationSecondOfDay + sliceTimeoutSeconds
        return if (windowEnd <= 86_400L) {
            dayActive(dayIndex) && secondOfDay >= activationSecondOfDay && secondOfDay < windowEnd
        } else {
            val overflow = windowEnd - 86_400L
            (dayActive(dayIndex) && secondOfDay >= activationSecondOfDay) ||
                (dayActive(prevDayIndex) && secondOfDay < overflow)
        }
    }

    /** Seconds remaining until the active window closes; 0 if not active. */
    fun secondsUntilClose(secondOfDay: Long): Long {
        val windowEnd = activationSecondOfDay + sliceTimeoutSeconds
        val remaining = if (windowEnd <= 86_400L) {
            windowEnd - secondOfDay
        } else if (secondOfDay >= activationSecondOfDay) {
            windowEnd - secondOfDay
        } else {
            (windowEnd - 86_400L) - secondOfDay
        }
        return remaining.coerceAtLeast(0L)
    }
}
