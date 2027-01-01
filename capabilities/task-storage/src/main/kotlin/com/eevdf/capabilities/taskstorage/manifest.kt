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
        Address("task-storage", "press.wait"),   // answers when every press so far is counted
        Address("task-storage", "order.write"),   // works out lag and virtual deadlines again
        // 7.97.0: served by `account/account-endpoints.kt`, the one writer of every counted number.
        Address("task-storage", "account", "figures.write"),   // total time, runs, quota, budget and load follow from the presses
        Address("task-storage", "account", "vrt.write"),   // the VRT of tasks and hardlinks follows from the runs
        Address("task-storage", "account", "vrt-move.create"),   // moves a VRT: new, woke up, got a slot, a new home
        Address("task-storage", "clock-match.write"),   // which device this is, and how two devices' clocks compared
        Address("task-storage", "timeline.read"),   // the timeline between two times, worked out from the presses
        Address("task-storage", "backup-copy.create"),   // one checked copy of the database, for a backup
        // Presses came from another device or a backup: history and totals follow (7.73.0; bus v2 since 7.80.2).
        Address("task-storage", "merged-data.changed"),
        Address("task-storage", "hidden.changed"),   // a feature hides other tasks than before
    )

    override val calls: Set<Address> = setOf(
        Address("task-links", "place", "place.read"),   // a socket: where each task of a list is shown
        Address("task-links", "place", "path.read"),   // a socket: the groups above each place a task was started from
        Address("task-links", "place", "shown.read"),   // a socket: who is hidden with its groups (7.98.22)
        Address("task-links", "place", "place.check"),   // a socket: may a task be in this group
        Address("task-links", "place", "home.select"),   // a socket: which groups are inside each other
        Address("task-scheduling", "fair", "vrt.read"),
        Address("task-scheduling", "fair", "lag.count"),   // a socket: lag and virtual deadline of all tasks
        Address("task-scheduling", "fair", "lag.read"),   // a socket: a task goes to sleep
        Address("task-scheduling", "fair", "place.read"),   // a socket: a task is new or wakes up
        Address("task-scheduling", "quota", "quota.count"),   // a socket
        Address("task-scheduling", "deadline", "deadline.count"),   // a socket
        Address("task-scheduling", "load", "load.count"),   // a socket: the history
        Address("task-scheduling", "load", "load.read"),   // a socket: the account
        Address("task-scheduling", "slots", "slot.read"),   // a socket: a waiting task cannot be put to sleep
        Address("task-scheduling", "slots", "slot.check"),   // a socket: a task arrives in a group
        Address("task-scheduling", "slots", "slot.select"),   // a socket: who gets the free slots
        Address("logic-gate", "hidden.read"),   // a socket: which tasks are hidden
        Address("task-scheduling", "sleep", "wake.read"),   // a socket: the wake pass
    )
    // A folder's packet leaves by its own switch file first, so each folder lists what it sends.
    override val switchCalls: Map<String, Set<Address>> = mapOf(
        "account" to setOf(
            Address("task-scheduling", "fair", "vrt.read"),
            Address("task-scheduling", "quota", "quota.count"),
            Address("task-scheduling", "deadline", "deadline.count"),
            Address("task-scheduling", "load", "load.read"),
            Address("task-storage", "order.write"),
        ),
    )

    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.MERGED_DATA_CHANGED, Multicasts.HIDDEN_CHANGED)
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
 * 7.97.0: the VRT math is asked over the network (`scheduler.vrt.read`), as the first rule folder with its own switch. The other rule
 * folders are still called directly and follow one by one.
 */
