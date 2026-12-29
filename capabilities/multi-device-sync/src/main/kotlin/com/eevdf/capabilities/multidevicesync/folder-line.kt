package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node

/**
 * The phone part of a device id (7.86.0). A user whose sync folder is inside the app is a device of its own, `<phone's id>u<user>`. For the
 * alarm, the clocks and the links to other devices, all users of one phone are still one phone, as they are on a shared SD card.
 */
internal fun phoneOf(device: String): String = device.take(PHONE_ID)
private const val PHONE_ID = 12

/** This device and the devices chosen to sync with, as `devices.read` answers them. */
internal data class SyncDevices(
    val id: String,
    /** Sync with other devices is on. */
    val withDevices: Boolean,
    /** Keep the link while the app is closed. */
    val keepAlive: Boolean,
    val peers: List<Peer>,
    /** Changes here are not known to be on another device yet; only filled in when asked for. */
    val waiting: Boolean,
) {
    val phone: String get() = phoneOf(id)

    /** [deviceId] is learned at the first connection. */
    data class Peer(val address: String, val name: String, val deviceId: String?)
}

/**
 * The asking side of the `folder/` messages (7.79.3): what the coordinator and the links want from the shared folder goes out as a
 * local packet, so they do not name the classes that read and write it. The answering side is `folder/folder-endpoints.kt`.
 */
internal class FolderLine(net: CoreRouter) {
    private val port = net.port(Node("multi-device-sync", "folder-line.kt"))

    /** Writes this member's changes to the folder: lines and bytes. Ask only while holding the sync lock. Throws when it did not work. */
    suspend fun write(): Pair<Int, Long> = ask(JOURNAL_WRITE, Fields.EMPTY, LOCAL_WRITE_MS).let { it.long("lines").toInt() to it.long("bytes") }

    /** One full sync with the folder; the answer says what it did. Ask only while holding the sync lock. Throws when it did not work. */
    suspend fun round(keepMine: Boolean): Fields = ask(ROUND_START, Fields.of("keepMine" to keepMine), LOCAL_LONG_MS)

    /**
     * Brings this member over to the folder inside the app ([own]) or back to the SD card. [fresh]: without the card, which is not there;
     * the folder starts empty. Ask only while holding the sync lock. Throws with the reason when it did not work.
     */
    suspend fun move(own: Boolean, fresh: Boolean) { ask(FOLDER_WRITE, Fields.of("own" to own, "fresh" to fresh), LOCAL_LONG_MS) }

    /** Null when no folder is chosen or it cannot be read. */
    suspend fun devices(withWaiting: Boolean = false): SyncDevices? {
        val f = try { ask(DEVICES_READ, Fields.of("withWaiting" to withWaiting), LOCAL_SMALL_MS) } catch (_: IllegalStateException) { return null }
        return SyncDevices(
            f.string("id"), f.boolean("withDevices"), f.boolean("keepAlive"),
            (1..f.long("peers").toInt()).map { n -> SyncDevices.Peer(f.string("address$n"), f.string("name$n"), f.stringOr("device$n", "").ifEmpty { null }) },
            f.booleanOr("waiting", false),
        )
    }

    /** Switches the sync with other devices; [chosen] (address to name) replaces the chosen devices, null leaves them. Throws when it was not saved. */
    suspend fun setDevices(on: Boolean, chosen: Map<String, String>?) {
        val list = chosen?.entries?.flatMapIndexed { i, (address, name) -> listOf("address${i + 1}" to address, "name${i + 1}" to name) }.orEmpty()
        val count = if (chosen == null) emptyList() else listOf("peers" to chosen.size)
        ask(DEVICES_WRITE, Fields.of("withDevices" to on, *count.toTypedArray(), *list.toTypedArray()), LOCAL_SMALL_MS)
    }

    suspend fun setKeepAlive(on: Boolean) { ask(DEVICES_WRITE, Fields.of("keepAlive" to on), LOCAL_SMALL_MS) }

    /** The device at [address] turned out to be [device]. */
    suspend fun learned(address: String, device: String) { ask(DEVICES_WRITE, Fields.of("learnedAddress" to address, "learnedDevice" to device), LOCAL_SMALL_MS) }

    private suspend fun ask(to: Address, fields: Fields, waitMs: Long): Fields = port.askLocal(to, fields, waitMs)

    private companion object {
        val JOURNAL_WRITE = Address("multi-device-sync", "folder", "journal.write")
        val ROUND_START = Address("multi-device-sync", "folder", "round.start")
        val FOLDER_WRITE = Address("multi-device-sync", "folder", "folder.write")
        val DEVICES_READ = Address("multi-device-sync", "folder", "devices.read")
        val DEVICES_WRITE = Address("multi-device-sync", "folder", "devices.write")
    }
}
