package com.eevdf.capabilities.multidevicesync

import android.content.Context
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.network.CoreRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/**
 * The switch of the `link/` folder (7.79.5): the ONLY file of this folder that the coordinator may use. Orders arrive as local packets
 * (see [LinkEndpoints]) and what a round did leaves as one. Quick looks (is a link open, is Bluetooth on) stay plain functions, and so
 * does [connect], which is called every few seconds and would only crowd the bus log.
 *
 * It holds the open links, so it is made once per coordinator and is not an `object`.
 */
internal class LinkSwitch(
    context: Context,
    net: CoreRouter,
    clock: Clock,
    scope: CoroutineScope,
    /** The coordinator's one lock: a round never overlaps a local sync, a restore or another round. */
    lock: Mutex,
    folder: FolderLine,
    channels: DeviceChannels,
    openExchange: (steady: () -> DeviceExchange.Steady, onProgress: (Long) -> Unit) -> DeviceExchange?,
    private val syncEnabled: () -> Boolean,
    onScreen: () -> Boolean,
    /** After a round: notes what the other device proved to have. */
    confirm: (DeviceExchange.Result) -> Unit,
    onStatus: (String) -> Unit,
    onFailure: suspend (String) -> Unit,
    /** Bluetooth went on or off. */
    onRadio: () -> Unit,
) {
    private val radio = RadioLine(net)
    private val clocks = ClockReport(context, net)
    private val desk: LinkEndpoints = LinkEndpoints(net, { links }, radio, onRadio)
    private val links: PhoneLinks = PhoneLinks(
        radio = radio, channels = channels, clock = clock, scope = scope, lock = lock, folder = folder,
        openExchange = { progress -> openExchange(clocks::steady, progress) },
        ready = { ready(it) }, mayDial = { onScreen() || it.keepAlive },
        onRound = { round ->
            scope.launch {
                confirm(round)
                desk.report(round)
                clocks.met(round) { folder.devices()?.id }
            }
        },
        onStatus = onStatus, onFailure = onFailure,
    )

    init { desk.serve() }

    /** Asks `bluetooth` how the radio is: when the app opens, and after the permission may have changed. */
    suspend fun look() = radio.look()

    val isAvailable: Boolean get() = radio.state.available
    fun hasPermission(): Boolean = radio.state.permitted
    fun isOn(): Boolean = radio.state.on

    /** Paired devices as (name, address), for the settings screen. */
    suspend fun pairedDevices(): List<Pair<String, String>> = radio.paired()

    /** Could the chosen devices be linked now: sync and Bluetooth sync on, a device chosen, the radio on and allowed. */
    fun ready(s: SyncDevices?): Boolean =
        syncEnabled() && s != null && s.bluetooth && s.peers.isNotEmpty() && isAvailable && hasPermission() && isOn()

    fun anyOpen(): Boolean = links.anyOpen()
    fun linkedTo(device: String): Boolean = links.linkedTo(device)

    /** Dials the chosen devices whose time it is. */
    suspend fun connect(devices: SyncDevices) = links.connect(devices)

    /** Tells task-storage, once, which device this profile lives on. */
    suspend fun livesOn(device: String?) = clocks.livesOn(device)

    companion object {
        /** The folder's name, which is also the switch's name in addresses and in the manifest. */
        const val FOLDER = "link"
    }
}
