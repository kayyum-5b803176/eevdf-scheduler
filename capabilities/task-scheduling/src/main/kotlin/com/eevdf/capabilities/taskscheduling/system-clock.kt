package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.clock.Clock

/** Real system clock. The single allowed `System.currentTimeMillis()` in the app. */
class SystemClock : Clock {
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
}
