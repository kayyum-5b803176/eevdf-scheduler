package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts
import com.eevdf.kernel.network.Priority
import com.eevdf.kernel.network.ResourceProfile

object MultiDeviceSyncManifest : CapabilityManifest {
    override val capabilityId = "multi-device-sync"
    override val shortName = "sync"

    // Nothing on bus v1 any more (7.80.6): everything arrives and leaves over bus v2.
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    // The alarm commands it sends to alarm-ringer over the packet network (7.36.0): keep this phone's alarm in step with the other one.
    // The alarm commands it sends to alarm-ringer (7.36.0) and its claim on `foreground-service` for the background link (7.38.0).
    override val joins: Set<Address> = setOf(Address("group", "app", "app.stop"))   // finishes before the app shuts down (7.90.0)

    override val calls: Set<Address> = setOf(
        Address("alarm-ringer", "schedule.start"),
        Address("alarm-ringer", "schedule.pause"),
        Address("alarm-ringer", "ring.stop"),
        Address("foreground-service", "claim.start"),
        Address("foreground-service", "claim.stop"),
        Address("task-storage", "clock-match.write"),   // which device this is and how two clocks compared (7.74.0)
        // The other users of this phone (7.86.0).
        Address("adb", "permission.check"),
        Address("adb", "users.read"),
        Address("adb", "connection.start"),
        Address("adb", "connection.stop"),
    )
    // The other devices (7.91.0): whoever can reach them plugs in, and gets these questions under its own id. It reports by itself with
    // `Multicasts.RADIO_CHANGED` and `CONNECTION_CHANGED`, and hands over the bytes as a `ConnectionSource`.
    override val slots: Map<String, String> = mapOf("sync.connection" to "a way to reach other devices, for the list Other devices")
    override val slotCalls: Map<String, Set<String>> = mapOf(
        "sync.connection" to setOf("radio.read", "devices.read", "listening.start", "listening.stop", "connection.start", "connection.stop"),
    )

    // What each folder may send, through its own switch file. The files in the top folder (the coordinator and the `-line.kt` files) have
    // no switch: they leave straight by this router, and their questions to the folders never leave the capability.
    // `folder/` and `engine/` only answer.
    override val switchCalls: Map<String, Set<Address>> = mapOf(
        "alarm" to setOf(
            Address("alarm-ringer", "schedule.start"),
            Address("alarm-ringer", "schedule.pause"),
            Address("alarm-ringer", "ring.stop"),
        ),
        // `link/link-switch.kt` (7.79.5): how the clocks of two devices compared, and its report after a round.
        "link" to setOf(
            Address("adb", "permission.check"),
            Address("adb", "users.read"),
            Address("adb", "connection.start"),
            Address("adb", "connection.stop"),
            Address("task-storage", "clock-match.write"),
            Address("multi-device-sync", "exchange.changed"),
        ),
    )
    // 7.37.0: "should this phone ring?" is a packet-network endpoint, and critical: it decides whether an alarm rings.
    override val serves: Set<Address> = setOf(
        Address("multi-device-sync", "alarm", "ring.check"),   // should this phone ring for that timer?
        Address("multi-device-sync", "alarm", "wake.check"),       // should a wake ring here? (7.78.0)
        Address("multi-device-sync", "alarm", "wake.changed"),     // hears that a wake was set or answered here (7.78.0)
        Address("multi-device-sync", "task.changed"),     // hears that tasks were saved here (7.78.6)
        Address("multi-device-sync", "settings.changed"),   // hears that a setting was saved in its table here (7.81.0)
        Address("multi-device-sync", "alarm", "alarm.changed"),    // the alarm rings here, or was stopped here (7.80.6)
        // 7.80.1: what the coordinator tells `alarm/`.
        Address("multi-device-sync", "alarm", "ring-mode.write"),      // every phone rings, or only the one used last
        Address("multi-device-sync", "alarm", "ring-owner.write"),     // this phone is the one in use
        Address("multi-device-sync", "alarm", "scheduled-run.write"),  // the run this phone's alarm is set for
        Address("multi-device-sync", "alarm", "shared-alarm.apply"),   // a merge brought changes
        // 7.79.3: what `folder/folder-endpoints.kt` answers about the shared folder.
        Address("multi-device-sync", "folder", "journal.write"),   // write my changes
        Address("multi-device-sync", "folder", "round.start"),     // one full sync: send, read, tidy
        Address("multi-device-sync", "folder", "devices.read"),    // this device and the chosen devices
        Address("multi-device-sync", "folder", "devices.write"),   // changes the chosen devices, or the switches for them
        Address("multi-device-sync", "folder", "folder.write"),    // from the card into the app, or back (7.86.0)
        // 7.79.4: what `engine/engine-endpoints.kt` does to the database.
        Address("multi-device-sync", "engine", "copy.create"),   // a safety copy of the database
        Address("multi-device-sync", "engine", "join.start"),   // first time in a group
        Address("multi-device-sync", "engine", "runs.apply"),   // one running task after a merge
        Address("multi-device-sync", "engine", "backup-rows.apply"),   // merge a backup
        Address("multi-device-sync", "engine", "tasks.start"),   // tasks take part in the sync, or not
        Address("multi-device-sync", "engine", "tasks.pause"),   // tasks stop taking part in the sync
        // 7.79.5: what `link/link-endpoints.kt` answers, and what it reports to the coordinator.
        Address("multi-device-sync", "link", "link.start"),   // opens the links to the chosen devices and the other users
        Address("multi-device-sync", "link", "link.stop"),   // closes the links
        Address("multi-device-sync", "link", "exchange.start"),        // a round with the linked devices
        Address("multi-device-sync", "exchange.changed"),     // hears what a round did
        Address("multi-device-sync", "screen.changed"),       // the app came on the screen or left it (7.80.4)
        Address("multi-device-sync", "service-claim.changed"),   // Android refused the background link (7.80.4)
        Address("multi-device-sync", "stop"),       // the app shuts down (7.88.0)
        Address("multi-device-sync", "start"),      // the toolbar's sync icon (7.80.2)
        Address("multi-device-sync", "status.read"),          // how the sync is doing (7.80.2)
        Address("multi-device-sync", "backup.apply"),         // a restore, answered when it is over (7.80.3)
        Address("multi-device-sync", "safety-copies.read"),   // the copies made before a restore or before joining (7.80.3)
        Address("multi-device-sync", "link", "radio.changed"),         // hears that a radio went on or off (7.80.0)
        Address("multi-device-sync", "link", "connection.changed"),    // hears that another device or another user of this phone connected (7.80.0)
    )
    // 7.80.2: what it tells the others; nobody has to listen to the news, they are for the bus log.
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.SYNC_STATUS_CHANGED, Multicasts.MERGED_DATA_CHANGED, Multicasts.SYNC_NEWS_CHANGED)
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.SETTINGS_CHANGED, Multicasts.WAKE_CHANGED, Multicasts.TASK_CHANGED, Multicasts.RADIO_CHANGED, Multicasts.CONNECTION_CHANGED,
        Multicasts.SCREEN_CHANGED, Multicasts.SERVICE_CLAIM_CHANGED, Multicasts.ALARM_CHANGED)
    // Bulk (7.44.0): under load its packets are shed first. The alarm asks "should this ring?" with a fail-open default, so a Busy
    // answer there still rings.
    override val profile = ResourceProfile(priority = Priority.BULK, maxConcurrent = 4, queue = 8)
    override val critical: Set<Address> = setOf(Address("multi-device-sync", "alarm", "ring.check"), Address("multi-device-sync", "alarm", "wake.check"))
    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // Nothing this capability misses can lose data, because none of these
        // topics is how a change is *recorded* — that is done by triggers
        // inside the database, in the same transaction as the change itself.
        // The topics only decide WHEN the recorded changes are written out:
        //
        //  task.changed / screen.changed / sync.now-requested missed
        //      → the changes stay recorded and leave on the next sync
        //        (next app open at the latest).
        //  backup.restore-requested missed
        //      → the restore does not happen and the backup screen reports
        //        that nothing was changed; the user's data is untouched.
        //  service-claim.changed missed (or foreground-service unavailable)
        //      → the link just is not kept alive while the app is closed; sync
        //        works while the app is open, as before the setting was turned on.
    }
}

/**
 * ALSO ANSWERS the `sync.ring.check` endpoint (v6.42.0): asked by
 * alarm-ringer at expiry; answered from memory by AlarmSync (Swarm / Handover).
 * If this capability is unavailable the asker gets no answer and rings —
 * the safe default.
 *
 * ALSO ANSWERS `safety-copies.read`
 * (bus v2 since 7.80.3):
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
 *    since v6.10.8). The toolbar dot now reads `sync-status.changed`, the
 *    icon tap asks `sync.start`.
 */
