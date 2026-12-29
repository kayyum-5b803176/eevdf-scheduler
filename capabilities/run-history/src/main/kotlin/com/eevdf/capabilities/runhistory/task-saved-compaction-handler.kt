package com.eevdf.capabilities.runhistory

import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Multicasts

/**
 * Wires this capability's declared membership of the multicast `task.changed` (manifest.kt) to
 * a real call: every save opportunistically ticks [RunLogRepository]'s
 * throttled compaction check.
 *
 * WHY THIS, SPECIFICALLY, FOR run-history
 * ----------------------------------------
 * The actual per-run logging ([RunLogRepository.recordRun]) is NOT moved
 * behind this subscription — it stays a direct call from `TaskRepository`
 * (task-storage), because it needs data `task.changed` (just a task
 * id) doesn't carry: the session's start epoch, duration, and load-average
 * snapshot. That direct edge is the same shape as the `task-schedule-bridge`
 * exception documented in task-storage's own manifest, just not yet called
 * out there by name.
 *
 * What `task.changed` DOES give this capability is a reason to run
 * [RunLogRepository.compactIfDue] outside the timer-session path — a device
 * that's only creating/editing/completing tasks, never actually running a
 * countdown, previously never triggered the 30-day / 365-day tier rollups at
 * all.
 */
class TaskSavedCompactionHandler(
    private val runLog: RunLogRepository,
    net: CoreRouter,
) : CapabilityStart {
    init {
        val changed = Address("run-history", "task.changed")
        net.serve(changed, "task-saved-compaction-handler.kt", EndpointHandler<Fields, Unit> { _ -> runLog.compactIfDue() })
        net.subscribe(Multicasts.TASK_CHANGED, changed)
    }
}
