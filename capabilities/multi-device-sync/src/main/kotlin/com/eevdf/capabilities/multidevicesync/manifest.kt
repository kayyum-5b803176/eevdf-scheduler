package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.RequestTopic
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Priority
import com.eevdf.kernel.network.ResourceProfile

object MultiDeviceSyncManifest : CapabilityManifest {
    override val capabilityId = "multi-device-sync"
    override val shortName = "sync"

    override val publishes: Set<Topic<*>> = setOf(
        Topics.SYNC_STATUS_CHANGED,
        Topics.SYNC_LOCAL_PUBLISHED,
        Topics.SYNC_REMOTE_APPLIED,
        Topics.SYNC_FAILED,
        Topics.SYNC_MAINTENANCE,
        Topics.SYNC_DEVICE_EXCHANGED,
        Topics.BACKUP_RESTORE_FINISHED,
        // v6.42.0 — one alarm across phones (AlarmSync): stop here because it
        // was stopped elsewhere; with the app closed, keep this phone's alarm
        // in step with a timer started/paused on the other phone.
        // "Keep syncing when the app is closed": a claim on the shared foreground service.
    )

    override val subscribes: Set<Topic<*>> = setOf(
        Topics.APP_FOREGROUND_CHANGED,
        Topics.SYNC_NOW_REQUESTED,
        Topics.BACKUP_RESTORE_REQUESTED,
        // v6.42.0 — learn which alarm rings here, and that it was stopped here.
        Topics.ALARM_RINGING,
        Topics.ALARM_STOPPED,
        Topics.FOREGROUND_SERVICE_REFUSED,
    )
    // The alarm commands it sends to alarm-ringer over the packet network (7.36.0): keep this phone's alarm in step with the other one.
    // The alarm commands it sends to alarm-ringer (7.36.0) and its claim on `foreground-service` for the background link (7.38.0).
    override val calls: Set<Address> = setOf(
        Address("alarm-ringer", "schedule.start"),
        Address("alarm-ringer", "schedule.pause"),
        Address("alarm-ringer", "ring.stop"),
        Address("foreground-service", "claim.start"),
        Address("foreground-service", "claim.stop"),
        Address("task-storage", "clock-match.write"),   // which device this is and how two clocks compared (7.74.0)
        Address("settings-storage", "values.read"),       // the settings here, and putting synced ones in use (7.77.1)
        Address("settings-storage", "values.apply"),
    )
    // The folder `logic/` has a switch file (`logic/logic-switch.kt`); what its files may send is everything this capability calls. `folder/` (`folder/folder-switch.kt`) and `engine/` (`engine/engine-switch.kt`) send nothing.
    override val switchCalls: Map<String, Set<Address>> = mapOf(
        "logic" to setOf(
            Address("alarm-ringer", "schedule.start"),
            Address("alarm-ringer", "schedule.pause"),
            Address("alarm-ringer", "ring.stop"),
            Address("foreground-service", "claim.start"),
            Address("foreground-service", "claim.stop"),
            Address("settings-storage", "values.read"),
            Address("settings-storage", "values.apply"),
            // Asked of the `folder/` folder by `folder-line.kt` (7.79.3); these packets stay inside this capability.
            Address("multi-device-sync", "folder", "journal.write"),
            Address("multi-device-sync", "folder", "round.start"),
            Address("multi-device-sync", "folder", "devices.read"),
            Address("multi-device-sync", "folder", "devices.write"),
            // And of `engine/` by `engine-line.kt` (7.79.4).
            Address("multi-device-sync", "engine", "copy.create"),
            Address("multi-device-sync", "engine", "join.start"),
            Address("multi-device-sync", "engine", "runs.apply"),
            Address("multi-device-sync", "engine", "backup.apply"),
            Address("multi-device-sync", "engine", "tasks.start"),
            Address("multi-device-sync", "engine", "tasks.pause"),
            // And of `link/` by `link-line.kt` (7.79.5).
            Address("multi-device-sync", "link", "link.start"),
            Address("multi-device-sync", "link", "link.stop"),
            Address("multi-device-sync", "link", "exchange.start"),
        ),
        // `link/link-switch.kt` (7.79.5): how the clocks of two devices compared, and its report after a round.
        "link" to setOf(
            Address("task-storage", "clock-match.write"),
            Address("multi-device-sync", "logic", "exchange.changed"),
        ),
    )
    // 7.37.0: "should this phone ring?" is a packet-network endpoint, and critical: it decides whether an alarm rings.
    override val serves: Set<Address> = setOf(
        Address("multi-device-sync", "logic", "ring.check"),
        Address("multi-device-sync", "logic", "wake.check"),       // should a wake ring here? (7.78.0)
        Address("multi-device-sync", "logic", "wake.changed"),     // hears that a wake was set or answered here (7.78.0)
        Address("multi-device-sync", "logic", "task.changed"),     // hears that tasks were saved here (7.78.6)
        Address("multi-device-sync", "logic", "settings.changed"),   // hears that a setting changed here (7.77.1)
        // 7.79.3: what `folder/folder-endpoints.kt` answers about the shared folder.
        Address("multi-device-sync", "folder", "journal.write"),   // write my changes
        Address("multi-device-sync", "folder", "round.start"),     // one full sync: send, read, tidy
        Address("multi-device-sync", "folder", "devices.read"),    // this device and the chosen devices
        Address("multi-device-sync", "folder", "devices.write"),
        // 7.79.4: what `engine/engine-endpoints.kt` does to the database.
        Address("multi-device-sync", "engine", "copy.create"),   // a safety copy of the database
        Address("multi-device-sync", "engine", "join.start"),   // first time in a group
        Address("multi-device-sync", "engine", "runs.apply"),   // one running task after a merge
        Address("multi-device-sync", "engine", "backup.apply"),   // merge a backup
        Address("multi-device-sync", "engine", "tasks.start"),   // tasks take part in the sync, or not
        Address("multi-device-sync", "engine", "tasks.pause"),
        // 7.79.5: what `link/link-endpoints.kt` answers, and what it reports to the coordinator.
        Address("multi-device-sync", "link", "link.start"),
        Address("multi-device-sync", "link", "link.stop"),
        Address("multi-device-sync", "link", "exchange.start"),        // a round with the linked devices
        Address("multi-device-sync", "logic", "exchange.changed"),     // hears what a round did
    )
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.SETTINGS_CHANGED, Multicasts.WAKE_CHANGED, Multicasts.TASK_CHANGED)
    // Bulk (7.44.0): under load its packets are shed first. The alarm asks "should this ring?" with a fail-open default, so a Busy
    // answer there still rings.
    override val profile = ResourceProfile(priority = Priority.BULK, maxConcurrent = 4, queue = 8)
    override val critical: Set<Address> = setOf(Address("multi-device-sync", "logic", "ring.check"), Address("multi-device-sync", "logic", "wake.check"))
    override val answers: Set<RequestTopic<*, *>> = setOf(
        Topics.SAFETY_COPIES_REQUESTED,
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // Nothing this capability misses can lose data, because none of these
        // topics is how a change is *recorded* — that is done by triggers
        // inside the database, in the same transaction as the change itself.
        // The topics only decide WHEN the recorded changes are written out:
        //
        //  task.changed / app.foreground-changed / sync.now-requested missed
        //      → the changes stay recorded and leave on the next sync
        //        (next app open at the latest).
        //  backup.restore-requested missed
        //      → the restore does not happen and the backup screen reports
        //        that nothing was changed; the user's data is untouched.
        //  foreground-service.refused missed (or foreground-service unavailable)
        //      → the link just is not kept alive while the app is closed; sync
        //        works while the app is open, as before the setting was turned on.
    }
}

/**
 * ALSO ANSWERS the `multi-device-sync/logic/ring.check` endpoint (v6.42.0): asked by
 * alarm-ringer at expiry; answered from memory by AlarmSync (Swarm / Handover).
 * If this capability is unavailable the asker gets no answer and rings —
 * the safe default.
 *
 * ALSO ANSWERS one request topic, `Topics.SAFETY_COPIES_REQUESTED`
 * (`bus.respondTo`, not `subscribe`, so it is not in the sets above):
 * backup-restore asks which automatic safety copies exist.
 *
 * WHY THIS CAPABILITY CARRIES OUT RESTORES (v6.38.0)
 * --------------------------------------------------
 * A restore used to be "overwrite the .db file and kill the process", owned
 * by backup-restore with task-storage closing Room for it. It is now "merge
 * the backup's rows into the live database", which is exactly what this
 * capability's engine already does for sync. One engine, one lock: a restore
 * and a sync cannot overlap, and a restore made in one user reaches the
 * others the same way any edit does. backup-restore still owns everything
 * about the backup *file* (choosing it, unpacking it, the settings inside
 * it) and never imports this capability — it publishes a request.
 *
 * RETIRED (were this capability's, are gone)
 * ------------------------------------------
 *  - `Topics.TASK_CONFLICT_DETECTED` and the "sync blocked — N conflicts"
 *    dialog. Conflicts are settled by rule (newest change wins, per column
 *    for tasks; a later edit beats a delete), identically on every member,
 *    so there is nothing to ask the user.
 *  - `MultiUserSyncManager` (a global `object`), `SyncFieldGuard`,
 *    `TaskFieldClassification` and its test. The engine works from the
 *    database's own schema, so a new Task field needs no registration here.
 *  - The direct `task-list-screen → multi-device-sync` import (flagged debt
 *    since v6.10.8). The toolbar dot now reads `SYNC_STATUS_CHANGED`, the
 *    icon tap publishes `SYNC_NOW_REQUESTED`.
 */
