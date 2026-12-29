package com.eevdf.capabilities.backuprestore

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.network.Address

object BackupRestoreManifest : CapabilityManifest {
    override val capabilityId = "backup-restore"
    override val publishes: Set<Topic<*>> = setOf(Topics.BACKUP_EXPORT_REQUESTED)
    override val subscribes: Set<Topic<*>> = emptySet()
    // 7.70.2: wait until the paused run is saved, then ask for one checked copy of the database.
    override val calls: Set<Address> = setOf(
        Address("task-list-screen", "backup.wait"),
        Address("task-storage", "backup-copy.create"),
        // 7.80.3: bring in an unpacked backup, answered when it is over; and the safety copies kept.
        Address("multi-device-sync", "backup.apply"),
        Address("multi-device-sync", "safety-copies.read"),
    )

    override val slots: Map<String, String> = mapOf(
        "backup.after-restore" to "a box to tick in the restore window; its command is sent when the restored data is in",
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // Nothing depends on this capability: it only asks. A restore it asked for runs in multi-device-sync, in one transaction.
    }
}

/**
 * This capability owns the backup FILE: choosing it, the .zip container, the
 * settings inside it. It holds no reference to any other capability's
 * classes for restoring — it asks `sync.backup.apply` with the path of an
 * unpacked private database file, and the answer is how it ended
 * ([RestoreRun]). `sync.safety-copies.read` lists the automatic safety copies.
 *
 * v6.38.0 retired `backup.import-requested` (which made task-storage close
 * Room so this capability could overwrite the .db file and kill the
 * process). See `SyncEngine.restoreFrom` for why.
 */
