package com.eevdf.capabilities.multidevicesync.logic

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Brings two phones' sync folders up to date with each other over any pair of
 * byte streams — in the app a Bluetooth socket, in the tests a pipe.
 *
 * ── The idea ──────────────────────────────────────────────────────────────────
 *
 * Nothing new is merged here. Each phone's folder already holds every one of
 * its users' journals, snapshots and acks; after an exchange it also holds the
 * OTHER phone's. The users on each phone then read those files exactly as they
 * read their neighbours' on the same card. The merge engine never learns that
 * a second phone exists.
 *
 * ── Who is the authority for what ────────────────────────────────────────────
 *
 * Every member (an app install in one Android user) lives on exactly one
 * phone; its acks say which (`dev`). For a member's journal:
 *
 *  - on its HOME phone the files are the originals; the other phone only
 *    ever receives them, and only ever as exact appended copies;
 *  - when the home phone has deleted old files (everyone confirmed them), the
 *    other phone deletes its copies of the same files — never the reverse;
 *  - between two phones that are both NOT its home (7.75.0) copies are passed
 *    on, so phones that never meet still get each other's changes; files the
 *    home phone deleted are not brought back;
 *  - for a member whose home is not known yet (no ack so far), files are only
 *    ever added, never deleted.
 *
 * Snapshots: the newest two across both phones are kept on both. Acks: the
 * newest per member.
 *
 * ── Order on the wire ─────────────────────────────────────────────────────────
 *
 *   initiator → HELLO          (version, phone id, name, its clock)
 *   responder → HELLO
 *   initiator → INVENTORY      (+ the measured clock difference)
 *   responder → INVENTORY
 *   initiator → its files, END
 *   responder → its files, END
 *
 * Strictly one direction at a time, so neither side can block on a full
 * buffer. Deletions are applied only after BOTH directions completed; an
 * exchange cut off half-way leaves each folder valid and resumes next time
 * (a journal copy that is shorter than the original is simply continued).
 */
internal class DeviceExchange(
    private val folder: SyncFolder,
    private val deviceName: String,
    private val now: () -> Long,
    /** This device's steady clock and start number; null leaves the clocks out (7.74.0). */
    private val steady: (() -> Steady)? = null,
    /** Called with the running byte count, so a caller can tell a stalled link from a slow one. */
    private val onProgress: (Long) -> Unit = {},
) {
    data class Result(
        val remoteDevice: String,
        val remoteName: String,
        /** Other phone's clock minus ours, in ms; measured by the initiator, told to the responder. */
        val clockOffsetMs: Long,
        val filesSent: Int,
        val filesReceived: Int,
        val bytesSent: Long,
        val bytesReceived: Long,
        val filesDeleted: Int,
        /** Both devices' clocks at one moment; only on the side that measured, and only when both sides know about it. */
        val clocks: Clocks? = null,
        /**
         * My files at the start of this round, when the other device's list showed that it already had every journal byte of them; null
         * when something still had to be sent. Its own list is the proof: "sent" alone would not be (7.76.0).
         */
        val confirmed: List<SyncFolder.Entry>? = null,
    )

    /** Time since the device started, and which start it was. */
    class Steady(val boot: Long, val elapsed: Long)

    /** Mine and theirs at the same moment. */
    data class Clocks(
        val myElapsed: Long, val myAt: Long, val theirBoot: Long, val theirElapsed: Long, val theirAt: Long, val errorMs: Long,
    )

    /** Raised when the other side speaks a different protocol; the exchange stops without changing anything. */
    class ProtocolException(message: String) : IOException(message)

    private var sent = 0L
    private var received = 0L

    /** Who is on the other end, learned in the handshake. */
    class Peer(val deviceId: String, val name: String, @Volatile var clockOffsetMs: Long) {
        /** My two clocks at the greeting, as sent to the other side. */
        internal var mine: String? = null
        /** On the measuring side: the middle of the greeting, and half of how long it took. */
        internal var middle = 0L
        internal var error = 0L
    }

    /** One complete exchange on a fresh link: handshake, then one round. (The app keeps a live link — see [DeviceSession].) */
    @Throws(IOException::class)
    fun run(initiator: Boolean, input: InputStream, output: OutputStream): Result {
        val inp = DataInputStream(input.buffered(CHUNK * 2))
        val out = DataOutputStream(output.buffered(CHUNK * 2))
        val peer = handshake(initiator, inp, out)
        return round(initiator, inp, out, peer)
    }

    /**
     * HELLO both ways. The initiator measures the clock difference from the
     * round trip (other clock minus ours, assuming the delay is symmetric).
     */
    @Throws(IOException::class)
    fun handshake(initiator: Boolean, inp: DataInputStream, out: DataOutputStream): Peer {
        val myId = folder.deviceId()
        folder.clearIncoming()
        val steadyNow = steady?.invoke()
        val t0 = now()
        if (initiator) writeHello(out, myId, t0)
        val hello = readHello(inp)
        val t2 = now()
        if (!initiator) writeHello(out, myId, now())
        if (hello.deviceId == myId) throw ProtocolException("both phones use the same sync folder identity")
        return Peer(hello.deviceId, hello.name, if (initiator) hello.clock - (t0 + t2) / 2 else 0L).apply {
            if (steadyNow != null) mine = "${steadyNow.boot}|${t0 - steadyNow.elapsed}"
            middle = (t0 + t2) / 2
            error = (t2 - t0) / 2
        }
    }

    /**
     * One round: file lists both ways, then the files each side lacks — the
     * initiator's first, then the responder's — and only then deletions.
     * [onListed] runs the moment this side has taken its file list: anything
     * written after that point needs another round.
     */
    @Throws(IOException::class)
    fun round(
        initiator: Boolean,
        inp: DataInputStream,
        out: DataOutputStream,
        peer: Peer,
        onListed: () -> Unit = {},
    ): Result {
        sent = 0L
        received = 0L
        onListed()
        val myInventory = folder.inventory()
        val myHomes = folder.memberHomes()
        // The steady clock travels as one more entry of the member list: a device on an older version finds no member of that name.
        val myList = peer.mine?.let { myHomes + (CLOCK_ENTRY to it) } ?: myHomes
        val theirs: Inventory
        if (initiator) {
            writeInventory(out, peer.clockOffsetMs, myInventory, myList)
            theirs = readInventory(inp)
        } else {
            theirs = readInventory(inp)
            peer.clockOffsetMs = -theirs.offset
            writeInventory(out, 0L, myInventory, myList)
        }

        val myId = folder.deviceId()
        val homes = HashMap<String, String>(theirs.homes).apply { putAll(myHomes) }
        val plan = plan(myInventory, theirs.entries, myId, peer.deviceId, homes)

        val filesReceived: Int
        if (initiator) {
            sendAll(out, plan.send)
            filesReceived = receiveAll(inp)
        } else {
            filesReceived = receiveAll(inp)
            sendAll(out, plan.send)
        }

        var deleted = 0
        for (e in plan.delete) if (folder.deleteCopy(e.kind, e.name)) deleted++
        return Result(peer.deviceId, peer.name, peer.clockOffsetMs, plan.send.size, filesReceived, sent, received, deleted,
            if (initiator) clocks(peer, theirs.homes[CLOCK_ENTRY]) else null,
            myInventory.takeIf { plan.send.none { it.kind == 'j' } })
    }

    /** Wall clock minus steady clock is known on both sides, and the wall clocks were compared: so the steady clocks can be too. */
    private fun clocks(peer: Peer, theirs: String?): Clocks? {
        val my = peer.mine?.substringAfter('|')?.toLongOrNull() ?: return null
        val parts = theirs?.split('|')?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 2 } ?: return null
        val theirAt = peer.middle + peer.clockOffsetMs
        return Clocks(peer.middle - my, peer.middle, parts[0], theirAt - parts[1], theirAt, peer.error)
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Planning (pure; both sides run it on the same two inventories)
    // ═════════════════════════════════════════════════════════════════════════

    data class Transfer(val kind: Char, val name: String, val from: Long, val size: Long)
    data class Plan(val send: List<Transfer>, val delete: List<SyncFolder.Entry>)

    fun plan(
        mine: List<SyncFolder.Entry>,
        theirs: List<SyncFolder.Entry>,
        myDevice: String,
        theirDevice: String,
        homes: Map<String, String>,
    ): Plan {
        val send = ArrayList<Transfer>()
        val delete = ArrayList<SyncFolder.Entry>()
        val theirsByName = theirs.associateBy { it.kind to it.name }

        // Journals, member by member, oldest file first (a copy never has a
        // gap at the start except where the home phone deleted).
        val myJournals = mine.filter { it.kind == 'j' }.groupBy { folder.memberOf('j', it.name)!! }
        val theirJournals = theirs.filter { it.kind == 'j' }.groupBy { folder.memberOf('j', it.name) ?: "" }
        for ((member, files) in myJournals.toSortedMap()) {
            val home = homes[member]
            val theirFiles = theirJournals[member].orEmpty()
            if (home == theirDevice) {
                // They hold the originals. Copies of files they no longer have go.
                val oldestTheirs = theirFiles.mapNotNull { folder.segmentOf(it.name) }.minOrNull() ?: continue
                for (f in files) if ((folder.segmentOf(f.name) ?: continue) < oldestTheirs) delete.add(f)
                continue
            }
            if (home != null && home != myDevice) {
                // Neither side is home (three or more devices): both hold copies, and both pass on what the other lacks. A copy only
                // starts later than the other's because the home phone deleted what came before, so older files are not brought back;
                // they go here too once every user of this phone has read them.
                val start = theirFiles.mapNotNull { folder.segmentOf(it.name) }.minOrNull() ?: 0
                val read = if (start > 0) folder.readUpTo(member, myDevice, homes) else 0
                for (f in files.sortedBy { folder.segmentOf(it.name) }) {
                    val segment = folder.segmentOf(f.name) ?: continue
                    if (segment < start) { if (segment < read) delete.add(f); continue }
                    val from = theirsByName['j' to f.name]?.size
                    if (from == null || from < f.size) send.add(Transfer('j', f.name, from ?: 0L, f.size))
                }
                continue
            }
            // Ours (or nobody knows yet): give them what they lack, oldest first.
            // A file of ours they deleted is not resent: they only delete copies
            // of OUR files after we did, so if they lack it, so do we.
            for (f in files.sortedBy { folder.segmentOf(it.name) }) {
                val other = theirsByName['j' to f.name]
                val from = other?.size ?: 0L
                if (other != null && from >= f.size) continue
                send.add(Transfer('j', f.name, from, f.size))
            }
        }

        // Snapshots: keep the newest two of both phones together.
        val allSnaps = (mine + theirs).filter { it.kind == 's' }.map { it.name }.distinct().sortedDescending()
        val keep = allSnaps.take(SyncFolder.KEEP_SNAPSHOTS).toSet()
        for (s in mine.filter { it.kind == 's' }) {
            if (s.name !in keep) delete.add(s)
            else if (theirsByName['s' to s.name] == null) send.add(Transfer('s', s.name, 0L, s.size))
        }

        // Acks: the newest per member, on both phones.
        val newestAck = (mine + theirs).filter { it.kind == 'a' }
            .groupBy { folder.memberOf('a', it.name) ?: "" }
            .mapValues { (_, v) -> v.maxOf { it.name } }
        for (a in mine.filter { it.kind == 'a' }) {
            val member = folder.memberOf('a', a.name) ?: continue
            if (a.name != newestAck[member]) delete.add(a)
            else if (theirsByName['a' to a.name] == null) send.add(Transfer('a', a.name, 0L, a.size))
        }
        return Plan(send, delete)
    }

    // ═════════════════════════════════════════════════════════════════════════
    // Wire format
    // ═════════════════════════════════════════════════════════════════════════

    private class Hello(val deviceId: String, val name: String, val clock: Long)
    private class Inventory(val offset: Long, val homes: Map<String, String>, val entries: List<SyncFolder.Entry>)

    private fun writeHello(out: DataOutputStream, id: String, clock: Long) {
        out.writeInt(MAGIC); out.writeInt(VERSION)
        out.writeUTF(id); out.writeUTF(deviceName.take(64)); out.writeLong(clock)
        out.flush()
    }

    private fun readHello(inp: DataInputStream): Hello {
        if (inp.readInt() != MAGIC) throw ProtocolException("not a Scheduler phone")
        val version = inp.readInt()
        if (version != VERSION) throw ProtocolException("the other phone runs a different sync version ($version)")
        return Hello(inp.readUTF(), inp.readUTF(), inp.readLong())
    }

    private fun writeInventory(out: DataOutputStream, offset: Long, entries: List<SyncFolder.Entry>, homes: Map<String, String>) {
        out.writeByte(T_INVENTORY.toInt())
        out.writeLong(offset)
        out.writeInt(homes.size)
        for ((m, d) in homes) { out.writeUTF(m); out.writeUTF(d) }
        out.writeInt(entries.size)
        for (e in entries) { out.writeByte(e.kind.code); out.writeUTF(e.name); out.writeLong(e.size) }
        out.flush()
    }

    /**
     * The next message type, skipping "start a round" and keep-alive bytes:
     * when both phones start a round at the same moment, each one's start
     * byte simply arrives where the other expected the round's first message.
     */
    private fun readType(inp: DataInputStream): Byte {
        while (true) {
            val t = inp.readByte()
            if (t != T_ROUND && t != T_PING) return t
        }
    }

    private fun readInventory(inp: DataInputStream): Inventory {
        if (readType(inp) != T_INVENTORY) throw ProtocolException("expected the file list")
        val offset = inp.readLong()
        val nHomes = inp.readInt()
        if (nHomes !in 0..MAX_ENTRIES) throw ProtocolException("bad member list")
        val homes = HashMap<String, String>()
        repeat(nHomes) { homes[inp.readUTF()] = inp.readUTF() }
        val n = inp.readInt()
        if (n !in 0..MAX_ENTRIES) throw ProtocolException("bad file list")
        val entries = ArrayList<SyncFolder.Entry>(n)
        repeat(n) {
            val kind = inp.readByte().toInt().toChar()
            val name = inp.readUTF()
            val size = inp.readLong()
            // Names that this folder would never hold are dropped, so a
            // misbehaving peer cannot make us read or write anything else.
            if (folder.fileFor(kind, name) != null && size >= 0) entries.add(SyncFolder.Entry(kind, name, size))
        }
        return Inventory(offset, homes, entries)
    }

    private fun sendAll(out: DataOutputStream, transfers: List<Transfer>) {
        val buffer = ByteArray(CHUNK)
        for (t in transfers) {
            val file = folder.fileFor(t.kind, t.name) ?: continue
            // A file can have grown since the inventory; send what was planned.
            RandomAccessFile(file, "r").use { raf ->
                var pos = t.from
                raf.seek(pos)
                while (pos < t.size) {
                    val n = raf.read(buffer, 0, minOf(CHUNK.toLong(), t.size - pos).toInt())
                    if (n <= 0) break
                    out.writeByte(T_CHUNK.toInt()); out.writeByte(t.kind.code); out.writeUTF(t.name)
                    out.writeLong(pos); out.writeInt(n); out.write(buffer, 0, n)
                    pos += n
                    sent += n
                    onProgress(sent + received)
                }
                out.writeByte(T_DONE.toInt()); out.writeByte(t.kind.code); out.writeUTF(t.name); out.writeLong(pos)
            }
        }
        out.writeByte(T_END.toInt())
        out.flush()
    }

    /** Receives files until END. Returns how many arrived complete. */
    private fun receiveAll(inp: DataInputStream): Int {
        val buffer = ByteArray(CHUNK)
        var complete = 0
        var tempName: String? = null
        var temp: File? = null
        var tempOut: FileOutputStream? = null
        val refused = HashSet<String>()
        try {
            while (true) {
                when (readType(inp)) {
                    T_END -> return complete
                    T_CHUNK -> {
                        val kind = inp.readByte().toInt().toChar()
                        val name = inp.readUTF()
                        val offset = inp.readLong()
                        val len = inp.readInt()
                        if (len !in 1..CHUNK) throw ProtocolException("bad chunk")
                        inp.readFully(buffer, 0, len)
                        received += len
                        onProgress(sent + received)
                        val key = "$kind/$name"
                        if (key in refused) continue
                        if (kind == 'j') {
                            if (!folder.appendCopy(name, offset, buffer, len)) refused.add(key)
                        } else {
                            if (tempName != key) {
                                tempOut?.close(); temp?.delete()
                                tempName = key
                                temp = folder.copyTemp(kind, name)
                                tempOut = temp?.let { FileOutputStream(it) }
                                if (temp == null || offset != 0L) { refused.add(key); tempOut?.close(); temp?.delete(); tempName = null; temp = null; tempOut = null; continue }
                            }
                            tempOut!!.write(buffer, 0, len)
                        }
                    }
                    T_DONE -> {
                        val kind = inp.readByte().toInt().toChar()
                        val name = inp.readUTF()
                        val size = inp.readLong()
                        val key = "$kind/$name"
                        if (key in refused) continue
                        if (kind == 'j') {
                            folder.syncFile('j', name)
                            if ((folder.fileFor('j', name)?.length() ?: -1L) == size) complete++
                        } else if (tempName == key) {
                            tempOut?.close(); tempOut = null
                            if (folder.finishCopy(kind, name, temp!!, size)) {
                                complete++
                                if (kind == 'a') dropOlderAcks(name)
                            }
                            tempName = null; temp = null
                        } else if (size == 0L) {
                            // an empty whole file: nothing was chunked
                            val t = folder.copyTemp(kind, name) ?: continue
                            t.writeBytes(ByteArray(0))
                            if (folder.finishCopy(kind, name, t, 0L)) complete++
                        }
                    }
                    else -> throw ProtocolException("unexpected message")
                }
            }
        } finally {
            tempOut?.close()
            temp?.delete()
        }
    }

    /** Once a member's newer ack arrived, its older ones are no longer the truth. */
    private fun dropOlderAcks(newest: String) {
        val member = folder.memberOf('a', newest) ?: return
        for (f in folder.ackFiles()[member].orEmpty()) if (f.name < newest) f.delete()
    }

    companion object {
        private const val MAGIC = 0x45564446 // "EVDF"
        /** 2: live link with rounds (6.41.0). A phone on 1 is told "different sync version". */
        const val VERSION = 2
        internal const val CHUNK = 32 * 1024
        private const val MAX_ENTRIES = 100_000
        private const val CLOCK_ENTRY = "#clock"

        private const val T_INVENTORY: Byte = 2
        private const val T_CHUNK: Byte = 3
        private const val T_DONE: Byte = 4
        private const val T_END: Byte = 5
        /** Between rounds: "let's do a round now". */
        internal const val T_ROUND: Byte = 6
        /** Between rounds: keep-alive, so a dead link is noticed. */
        internal const val T_PING: Byte = 7
        internal const val T_INVENTORY_PUBLIC: Byte = T_INVENTORY
    }
}
