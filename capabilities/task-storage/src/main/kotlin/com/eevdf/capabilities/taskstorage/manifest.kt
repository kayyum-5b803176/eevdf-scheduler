package com.eevdf.capabilities.taskstorage

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts

object TaskStorageManifest : CapabilityManifest {
    override val capabilityId = "task-storage"
    override val shortName = "task"
    override val publishes = setOf(Topics.CLASS_TASK_WOKE, Topics.WAKE_PROFILE_SET)
    override val subscribes = setOf(
        Topics.BACKUP_EXPORT_REQUESTED,
    )
    override val serves: Set<Address> = setOf(
        Address("task-storage", "call-mode.read"),   // the saved mode of the call switch
        Address("task-storage", "call-mode.write"),   // saves the mode of the call switch
        Address("task-storage", "press.create"),   // saves one press on Start or Stop
        Address("task-storage", "clock-match.write"),   // which device this is, and how two devices' clocks compared
        Address("task-storage", "timeline.read"),   // the timeline between two times, worked out from the presses
        Address("task-storage", "backup-copy.create"),   // one checked copy of the database, for a backup
        // Presses came from another device or a backup: history and totals follow (7.73.0; bus v2 since 7.80.2).
        Address("task-storage", "merged-data.changed"),
    )

    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.MERGED_DATA_CHANGED)
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.TASK_CHANGED)   // tasks were saved (task-news.kt, 7.78.6)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // FLAGGED, not yet resolved: task-storage is still reached by direct
        // import from ~15 not-yet-migrated files (task-list-screen,
        // add-task-screen, group-picker, notice-phase, countdown-timer,
        // call-autoswitch, links-screen, stats-screens, backup-restore,
        // multi-device-sync), not exclusively through the bus. Those direct
        // reads/writes have no crash-guard boundary today, so an unavailable
        // task-storage has no defined fallback for them yet. This gets
        // resolved capability-by-capability as each of those migrates
        // (Phase 4/5) and its task-storage calls move behind the bus or a
        // documented bridge — same pattern as feedback-cues' open debt note.
    }
}

/**
 * DOCUMENTED EXCEPTION (per the redesign's own §4): task-storage imports
 * task-scheduling's `task-schedule-bridge.kt` directly (Task <-> SchedTask
 * conversion in TaskRepository) — a compile-time dependency declared in this
 * module's build.gradle.kts, not routed through the bus. This is the one
 * sanctioned capability-to-capability import in the whole system.
 *
 * ALSO FLAGGED: `vruntime-staleness-regression-test.kt` (androidTest) imports
 * run-history's `RunLogRepository`/`RunSession` directly to test an
 * interaction between the two capabilities. This is test-only and doesn't
 * violate rule 3 in production code, but it's a direct cross-capability
 * class reference in a test, not a FakeBus-mediated one — worth revisiting
 * when run-history's bus wiring (task.changed) is fully in place.
 */
