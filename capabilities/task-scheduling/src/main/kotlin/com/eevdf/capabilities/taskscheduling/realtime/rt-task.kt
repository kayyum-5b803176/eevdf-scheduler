package com.eevdf.capabilities.taskscheduling

/** A task as the realtime rules see it. [rt]: null when it is not a realtime task. */
internal data class RtTask(val id: String, val parentId: String?, val isGroup: Boolean, val isCompleted: Boolean, val rt: RtConfig?) {
    val isRtConfigured: Boolean get() = rt?.isConfigured == true
}
