package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Connection
import com.eevdf.kernel.network.ConnectionSource
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Plug
import java.io.IOException

/**
 * All ways to other devices (7.91.0): one [RadioLine] for each capability plugged into `sync.connection`. The links only know a device's
 * address; this finds who can reach it.
 *
 * **An address says whose it is**: `owner/address`, for example `cable/7`. One of [FIRST] has no owner in front, as it was saved before there
 * could be others, so nobody has to choose the devices again and an older version of the app on the same card still reads its own.
 */
internal class Radios(net: CoreRouter, plugs: List<Plug>, private val sources: Set<ConnectionSource>) {
    private val lines: List<RadioLine> = plugs.mapNotNull { plug -> plug.answers?.let { RadioLine(net, it, plug.label) } }

    // ── For the page ──────────────────────────────────────────────────────────

    /** What the ways are called, for a text: "Bluetooth". */
    val names: String get() = lines.joinToString(" or ") { it.label }.ifEmpty { "connection to other devices" }
    val isAvailable: Boolean get() = lines.any { it.state.available }
    fun hasPermission(): Boolean = lines.any { it.state.available && it.state.permitted }
    /** The Android permissions that are still missing. */
    val missing: List<String> get() = lines.map { it.state }.filter { it.available && !it.permitted && it.permission.isNotEmpty() }.map { it.permission }
    /** The page of Android's settings where devices are paired; empty when there is none. */
    val settings: String get() = lines.firstOrNull { it.state.settings.isNotEmpty() }?.state?.settings.orEmpty()

    /** Why none of [peers] can be reached now (any device, when none is chosen), as a text; null when nothing is in the way. */
    fun problem(peers: List<SyncDevices.Peer>): String? {
        val ways = wanted(peers).ifEmpty { lines }
        val permitted = ways.filter { it.state.available && it.state.permitted }
        return when {
            ways.any { it.state.usable } -> null
            permitted.isNotEmpty() -> "${permitted.joinToString(" or ") { it.label }} is switched off"
            else -> ways.firstOrNull { it.state.available }?.let { "Allow \"${it.state.permissionName}\" for this app (needed once in every Android user)" } ?: "This phone has no $names"
        }
    }

    suspend fun look() = lines.forEach { it.look() }

    /** The devices that can be chosen, as (name, address). With more than one way, the name says which. */
    suspend fun paired(): List<Pair<String, String>> = lines.flatMap { line ->
        line.paired().map { (name, address) -> (if (lines.size > 1) "$name · ${line.label}" else name) to key(line.owner, address) }
    }

    // ── For the links ─────────────────────────────────────────────────────────

    fun usable(peers: List<SyncDevices.Peer>): Boolean = wanted(peers).any { it.state.usable }

    /** Does the way to [address] wait for devices now? Only then is it dialled. */
    fun listening(address: String): Boolean = line(address)?.state?.listening == true

    /** Is there a way to one of [peers] that could listen and does not? */
    fun idle(peers: List<SyncDevices.Peer>): Boolean = wanted(peers).any { it.state.usable && !it.state.listening }

    /** Starts to listen wherever one of [peers] could call. False when nothing new listens. */
    suspend fun startListening(peers: List<SyncDevices.Peer>): Boolean =
        wanted(peers).filter { it.state.usable && !it.state.listening }.map { it.startListening() }.any { it }

    suspend fun stopListening() = lines.forEach { it.stopListening() }

    @Throws(IOException::class)
    suspend fun connect(address: String): Long = line(address)?.connect(bare(address)) ?: throw IOException("nothing here can reach $address")

    /** The bytes of connection [id] to [address], once. */
    fun open(id: Long, address: String): Connection? = ownerOf(address).let { owner -> sources.firstOrNull { it.owner == owner } }?.open(id)

    suspend fun drop(id: Long, address: String) { line(address)?.drop(id) }

    /** A `radio.changed`; it says itself whose radio it is. */
    fun heard(f: Fields) { lines.firstOrNull { it.owner == f.sender }?.heard(f) }

    private fun line(address: String) = ownerOf(address).let { owner -> lines.firstOrNull { it.owner == owner } }
    private fun wanted(peers: List<SyncDevices.Peer>) = peers.map { ownerOf(it.address) }.let { owners -> lines.filter { it.owner in owners } }

    companion object {
        private const val FIRST = "bluetooth"
        fun key(owner: String, address: String): String = if (owner == FIRST) address else "$owner/$address"
        fun ownerOf(key: String): String = key.substringBefore('/', FIRST)
        fun bare(key: String): String = key.substringAfter('/')
    }
}
