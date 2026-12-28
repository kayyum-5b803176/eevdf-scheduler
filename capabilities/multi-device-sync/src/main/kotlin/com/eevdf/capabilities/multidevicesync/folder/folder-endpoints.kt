package com.eevdf.capabilities.multidevicesync

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields
import java.io.File

/**
 * What the `folder/` folder answers on the packet network (7.79.3): write my changes, one full sync, and this device with the chosen
 * devices. Flat [Fields] both ways. Registered by [FolderSwitch].
 *
 * A folder that cannot be used is an ordinary answer, `error`, and not an exception: a missing SD card is no fault of this capability.
 * `journal.write`, `round.start` and `folder.write` are asked by the coordinator while it holds the one sync lock; nothing here takes that lock.
 */
internal class FolderEndpoints(
    private val net: CoreRouter,
    /** The folder's real path; null when none is chosen or it is not there now. */
    private val dir: () -> File?,
    /** Why [dir] is null, for the user. */
    private val problem: () -> String,
    /** The two places a sync folder can be: chosen on the card (null when not there), and inside the app. */
    private val card: () -> File?,
    private val inside: () -> File,
    private val user: Int,
    private val me: () -> String,
    private val engine: () -> SyncEngine?,
    private val now: () -> Long,
    private val appVersion: () -> String,
    private val memberName: () -> String,
) {
    @Volatile private var session: SyncSession? = null
    private var sessionDir: File? = null
    @Volatile private var lastSeen = ""

    fun serve() {
        // {} → {lines, bytes}
        net.serve(JOURNAL_WRITE, FILE, EndpointHandler<Fields, Fields> { _ ->
            answerOrError { session().pushOnly().let { (lines, bytes) -> Fields.of("lines" to lines, "bytes" to bytes) } }
        })
        // {keepMine} → what the sync did, and `device`, this device's id
        net.serve(ROUND_START, FILE, EndpointHandler<Fields, Fields> { f ->
            val choice = if (f.boolean("keepMine")) SyncSession.JoinChoice.KEEP_MINE else SyncSession.JoinChoice.GROUP_ONLY
            answerOrError {
                val r = session().cycle(choice)
                sessionDir?.let { lastSeen = fingerprint(it, me()) }
                report(r)
            }
        })
        // {withWaiting} → {id, bluetooth, keepAlive, peers, address1, name1, device1 …, waiting}
        net.serve(DEVICES_READ, FILE, EndpointHandler<Fields, Fields> { f ->
            val withWaiting = f.booleanOr("withWaiting", false)
            answerOrError { devices(withWaiting) }
        })
        // {own, fresh} → {}: this member's files to the folder inside the app, or back to the card
        net.serve(FOLDER_WRITE, FILE, EndpointHandler<Fields, Fields> { f ->
            val own = f.boolean("own")
            val fresh = f.boolean("fresh")
            answerOrError { move(own, fresh); Fields.EMPTY }
        })
        // any of {bluetooth, keepAlive, peers with address1, name1 …, learnedAddress with learnedDevice}: only what is there is changed
        net.serve(DEVICES_WRITE, FILE, EndpointHandler<Fields, Fields> { f -> answerOrError { change(f); Fields.EMPTY } })
    }

    /** Copies only; the coordinator notes the choice when it worked. */
    private fun move(own: Boolean, fresh: Boolean) {
        val engine = engine() ?: throw IllegalStateException("Sync has not started yet")
        val inside = SyncFolder(inside(), me())
        if (own && fresh) {
            // Nothing old may stay: this member's journal goes on in a new file, as after a wiped card.
            File(inside(), SyncFolder.DIR).deleteRecursively()
        } else {
            val card = SyncFolder(card() ?: throw IllegalStateException(problem()), me())
            if (own) { OwnFolder.prepare(inside, card, user); OwnFolder.move(card, inside, me(), now) }
            else OwnFolder.move(inside, card, me(), now)
        }
        SyncSession.movedHome(engine)
        forget()
    }

    // ── For the switch ────────────────────────────────────────────────────────

    fun folder(): SyncFolder? = dir()?.let { SyncFolder(it, me()) }

    /** Another folder was chosen. */
    fun forget() { session = null; lastSeen = "" }

    /** Did another member's file grow or appear since the last full sync? A directory listing; no file is opened. */
    fun changed(): Boolean = dir()?.let { fingerprint(it, me()) != lastSeen } ?: false

    fun members(): List<SyncSession.Member> = session().members()
    fun bytes(): Long = session().folderBytes()

    // ── The work ──────────────────────────────────────────────────────────────

    /** One session per folder: it remembers which snapshots it has read. Throws when the folder cannot be used. */
    private fun session(): SyncSession {
        val dir = dir() ?: throw IllegalStateException(problem())
        val existing = session
        if (existing != null && sessionDir == dir) return existing
        val engine = engine() ?: throw IllegalStateException("Sync has not started yet")
        return SyncSession(engine, SyncFolder(dir, me()), now, appVersion(), memberName()).also {
            session = it
            sessionDir = dir
        }
    }

    private fun report(r: SyncSession.CycleResult): Fields {
        val some = ArrayList<Pair<String, Any>>()
        r.writeError?.let { some += "writeError" to it }
        runCatching { folder()?.deviceId() }.getOrNull()?.let { some += "device" to it }
        return Fields.of(
            "lines" to r.linesWritten, "bytes" to r.bytesWritten, "applied" to r.applied.applied, "parked" to r.applied.parked,
            "tables" to r.applied.tables.joinToString(","), "announced" to r.announced, "discarded" to r.discarded,
            "snapshotLoaded" to r.snapshotLoaded, "snapshotWritten" to r.snapshotWritten, "drift" to r.drift.joinToString(),
            "repairLoaded" to r.repairLoaded, "filesRemoved" to r.journalFilesRemoved, "damagedLines" to r.damagedLines, "gaps" to r.gaps,
            *some.toTypedArray(),
        )
    }

    private fun usable(): SyncFolder = folder() ?: throw IllegalStateException(problem())

    private fun devices(withWaiting: Boolean): Fields {
        val folder = usable()
        val s = folder.deviceSettings()
        val list = s.peers.flatMapIndexed { i, p ->
            listOf("address${i + 1}" to p.address, "name${i + 1}" to p.name) + listOfNotNull(p.deviceId?.let { "device${i + 1}" to it })
        }
        val waiting = if (withWaiting) listOf("waiting" to Confirmation.waiting(engine(), folder)) else emptyList()
        return Fields.of(
            "id" to s.id, "bluetooth" to s.bluetoothEnabled, "keepAlive" to s.keepAlive, "peers" to s.peers.size,
            *list.toTypedArray(), *waiting.toTypedArray(),
        )
    }

    /** One at a time: two changes at once would each write the file without the other. */
    @Synchronized private fun change(f: Fields) {
        val folder = usable()
        val s = folder.deviceSettings()
        val known = s.peers.associateBy { it.address }
        var peers = if ("peers" !in f.names) s.peers else (1..f.long("peers").toInt()).map { n ->
            val address = f.string("address$n")
            SyncFolder.PeerDevice(address, f.string("name$n"), known[address]?.deviceId)
        }
        if ("learnedAddress" in f.names) {
            val address = f.string("learnedAddress")
            val device = f.string("learnedDevice")
            peers = peers.map { if (it.address.equals(address, ignoreCase = true)) it.copy(deviceId = device) else it }
        }
        val next = s.copy(bluetoothEnabled = f.booleanOr("bluetooth", s.bluetoothEnabled), keepAlive = f.booleanOr("keepAlive", s.keepAlive), peers = peers)
        // Learning a device again changes nothing; a choice of the user is always written, as before.
        if (next != s || "learnedAddress" !in f.names) folder.saveDeviceSettings(next)
    }

    private companion object {
        const val FILE = "folder-endpoints.kt"
        val JOURNAL_WRITE = Address("multi-device-sync", "folder", "journal.write")
        val ROUND_START = Address("multi-device-sync", "folder", "round.start")
        val FOLDER_WRITE = Address("multi-device-sync", "folder", "folder.write")
        val DEVICES_READ = Address("multi-device-sync", "folder", "devices.read")
        val DEVICES_WRITE = Address("multi-device-sync", "folder", "devices.write")
    }
}
