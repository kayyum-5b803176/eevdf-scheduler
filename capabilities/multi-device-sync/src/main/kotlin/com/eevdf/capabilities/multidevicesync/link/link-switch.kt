package com.eevdf.capabilities.multidevicesync

import android.content.Context
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.network.ConnectionSource
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Plug
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/**
 * The switch of the `link/` folder (7.79.5): the ONLY file of this folder that the coordinator may use. Orders arrive as local packets
 * (see [LinkEndpoints]) and what a round did leaves as one. Quick looks (is a link open, is the radio on) stay plain functions, and so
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
    /** What is plugged into `sync.connection`. */
    plugs: List<Plug>,
    /** The bytes of a connection, whoever holds it. */
    sources: Set<ConnectionSource>,
    user: Int,
    /** The sync folder is the one inside the app. */
    own: () -> Boolean,
    known: UserLinks.Memory,
    openExchange: (steady: (() -> DeviceExchange.Steady)?, onProgress: (Long) -> Unit) -> DeviceExchange?,
    private val syncEnabled: () -> Boolean,
    onScreen: () -> Boolean,
    /** After a round: notes what the other device proved to have. */
    confirm: (DeviceExchange.Result) -> Unit,
    onStatus: (String) -> Unit,
    onFailure: suspend (String) -> Unit,
    /** A radio went on or off. */
    onRadio: () -> Unit,
) {
    private val radios = Radios(net, plugs, sources)
    private val clocks = ClockReport(context, net)
    private val desk: LinkEndpoints = LinkEndpoints(net, { links }, { users }, radios, onRadio)
    private val links: PhoneLinks = PhoneLinks(
        radios = radios, clock = clock, scope = scope, lock = lock, folder = folder,
        openExchange = { progress -> openExchange(clocks::steady, progress) },
        ready = { ready(it) }, mayDial = { onScreen() || it.keepAlive },
        onRound = { round ->
            scope.launch {
                confirm(round)
                desk.report(round, samePhone = false)
                clocks.met(round) { folder.devices()?.phone }
            }
            if (round.filesReceived > 0) users.changed()
        },
        onStatus = onStatus, onFailure = onFailure,
    )
    private val users: UserLinks = UserLinks(
        line = UserLine(net, sources), clock = clock, scope = scope, lock = lock, me = user, syncEnabled = syncEnabled, own = own, memory = known,
        openExchange = { progress -> openExchange(null, progress) },   // one phone, one clock
        onRound = { from, round ->
            scope.launch { desk.report(round, samePhone = true) }
            if (round.filesReceived > 0) { links.requestRound(); users.changed(except = from) }
        },
    )

    init { desk.serve() }

    /** Asks whoever is plugged in how its radio is: when the app opens, and after the permission may have changed. */
    suspend fun look() = radios.look()

    /** The ways to other devices, for the settings page: names, permissions and what is in the way. */
    val ways: Radios get() = radios

    /** The devices that can be chosen, as (name, address), for the settings page. */
    suspend fun pairedDevices(): List<Pair<String, String>> = radios.paired()

    /** Could the chosen devices be linked now: sync and sync with other devices on, a device chosen, its radio on and allowed. */
    fun ready(s: SyncDevices?): Boolean =
        syncEnabled() && s != null && s.withDevices && radios.usable(s.peers)

    /** Is there anyone to tell at once: a linked device, or another user of this phone? */
    fun anyone(): Boolean = links.anyOpen() || users.isOn()

    /** Was the permission for other users given? */
    suspend fun usersAllowed(): Boolean = users.allowed()

    /** The other users of this phone, and when each last exchanged with this one. */
    fun usersSeen(): Map<Int, Long> = users.seen()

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
