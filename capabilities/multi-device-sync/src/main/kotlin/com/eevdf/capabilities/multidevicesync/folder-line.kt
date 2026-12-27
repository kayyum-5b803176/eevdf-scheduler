package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** This device and the devices chosen to sync with, as `devices.read` answers them. */
internal data class SyncDevices(
    val id: String,
    val bluetooth: Boolean,
    /** Keep the link while the app is closed. */
    val keepAlive: Boolean,
    val peers: List<Peer>,
    /** Changes here are not known to be on another device yet; only filled in when asked for. */
    val waiting: Boolean,
) {
    /** [deviceId] is learned at the first connection. */
    data class Peer(val address: String, val name: String, val deviceId: String?)
}

/**
 * The asking side of the `folder/` messages (7.79.3): what the coordinator and the links want from the shared folder goes out as a
 * local packet, so they do not name the classes that read and write it. The answering side is `folder/folder-endpoints.kt`.
 *
 * A question is never cut off halfway: a job that is replaced by a newer one still hears what was written.
 */
internal class FolderLine(net: CoreRouter) {
    private val port = net.port(Node("multi-device-sync", LogicSwitch.FOLDER, "folder-line.kt"))

    /** Writes this member's changes to the folder: lines and bytes. Ask only while holding the sync lock. Throws when it did not work. */
    suspend fun write(): Pair<Int, Long> = ask(JOURNAL_WRITE, Fields.EMPTY, WRITE_MS).let { it.long("lines").toInt() to it.long("bytes") }

    /** One full sync with the folder; the answer says what it did. Ask only while holding the sync lock. Throws when it did not work. */
    suspend fun round(keepMine: Boolean): Fields = ask(ROUND_START, Fields.of("keepMine" to keepMine), ROUND_MS)

    /** Null when no folder is chosen or it cannot be read. */
    suspend fun devices(withWaiting: Boolean = false): SyncDevices? {
        val f = try { ask(DEVICES_READ, Fields.of("withWaiting" to withWaiting), SMALL_MS) } catch (_: IllegalStateException) { return null }
        return SyncDevices(
            f.string("id"), f.boolean("bluetooth"), f.boolean("keepAlive"),
            (1..f.long("peers").toInt()).map { n -> SyncDevices.Peer(f.string("address$n"), f.string("name$n"), f.stringOr("device$n", "").ifEmpty { null }) },
            f.booleanOr("waiting", false),
        )
    }

    /** Switches Bluetooth sync; [chosen] (address to name) replaces the chosen devices, null leaves them. Throws when it was not saved. */
    suspend fun setBluetooth(on: Boolean, chosen: Map<String, String>?) {
        val list = chosen?.entries?.flatMapIndexed { i, (address, name) -> listOf("address${i + 1}" to address, "name${i + 1}" to name) }.orEmpty()
        val count = if (chosen == null) emptyList() else listOf("peers" to chosen.size)
        ask(DEVICES_WRITE, Fields.of("bluetooth" to on, *count.toTypedArray(), *list.toTypedArray()), SMALL_MS)
    }

    suspend fun setKeepAlive(on: Boolean) { ask(DEVICES_WRITE, Fields.of("keepAlive" to on), SMALL_MS) }

    /** The device at [address] turned out to be [device]. */
    suspend fun learned(address: String, device: String) { ask(DEVICES_WRITE, Fields.of("learnedAddress" to address, "learnedDevice" to device), SMALL_MS) }

    private suspend fun ask(to: Address, fields: Fields, waitMs: Long): Fields = withContext(NonCancellable) {
        val reply = port.call<Fields, Fields>(to, fields, waitMs)
        val answer = reply.orNull() ?: throw IllegalStateException((reply as? Reply.Failed)?.reason ?: "no answer from the folder ($reply)")
        if ("error" in answer.names) throw IllegalStateException(answer.string("error"))
        answer
    }

    private companion object {
        val JOURNAL_WRITE = Address("multi-device-sync", "folder", "journal.write")
        val ROUND_START = Address("multi-device-sync", "folder", "round.start")
        val DEVICES_READ = Address("multi-device-sync", "folder", "devices.read")
        val DEVICES_WRITE = Address("multi-device-sync", "folder", "devices.write")

        // Far above what the work needs, a first sync of a long history included: a slow card must not count as a hang.
        const val SMALL_MS = 60L * 1000L
        const val WRITE_MS = 10L * 60L * 1000L
        const val ROUND_MS = 60L * 60L * 1000L
    }
}
