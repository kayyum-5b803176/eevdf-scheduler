package com.eevdf.capabilities.taskscheduling

/** A finished run: when it ended, epoch ms, and how long it was. */
data class RunEnd(val endAt: Long, val seconds: Long)

/** [seconds] used, as it was at [at] (epoch ms). [at] is 0 when nothing ran. */
data class Usage(val at: Long, val seconds: Long)
