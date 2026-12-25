package com.eevdf.capabilities.multidevicesync.logic

/**
 * "Another device has everything" (7.76.0), the green of the sync dot. The newest point of this member's journal is noted each time
 * another device's file list proves it holds it; as long as the journal has not grown past that point, nothing is waiting.
 */
internal object Confirmation {
    private const val KEY = "confirmed"

    /** How far [member]'s journal goes in [files]; null when it has none. */
    fun mark(files: List<SyncFolder.Entry>, member: String): String? =
        files.filter { it.kind == 'j' && it.name.startsWith("j-$member-") }.maxByOrNull { it.name }?.let { "${it.name}:${it.size}" }

    fun note(engine: SyncEngine, files: List<SyncFolder.Entry>) = engine.setMeta(KEY, mark(files, engine.peerId))

    /** The dot: other devices are chosen and none is known to have the newest changes. Without other devices the shared folder alone counts. */
    fun waiting(engine: SyncEngine?, folder: SyncFolder?): Boolean {
        val s = runCatching { folder?.deviceSettings() }.getOrNull() ?: return false
        if (!s.bluetoothEnabled || s.peers.isEmpty()) return false
        return runCatching { unconfirmed(engine!!, folder!!) }.getOrDefault(true)
    }

    /** True while changes of this member are not known to be on another device. */
    fun unconfirmed(engine: SyncEngine, folder: SyncFolder): Boolean =
        engine.hasPendingLocalChanges() || mark(folder.inventory(), engine.peerId) != engine.getMeta(KEY)
}
