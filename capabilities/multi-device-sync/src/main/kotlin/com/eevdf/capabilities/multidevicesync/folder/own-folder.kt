package com.eevdf.capabilities.multidevicesync

import java.io.File
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream

/**
 * Moving a member from one sync folder to another (7.86.0): from the SD card into the app, or back. Pure files; the caller holds the
 * sync lock, so this member writes nothing meanwhile.
 *
 * The two folders are brought together exactly as two devices are ([DeviceExchange]), so neither loses anything and other members may go
 * on writing to the card. Read positions stay valid, because a copied journal is byte for byte the original.
 */
internal object OwnFolder {

    /** The folder inside the app is a device of its own. [user]'s id starts with the card's, which keeps both recognisable as one phone. */
    fun prepare(own: SyncFolder, card: SyncFolder, user: Int) {
        val s = card.deviceSettings()
        own.saveDeviceSettings(s.copy(id = phoneOf(s.id) + "u" + user))
    }

    /** Afterwards [to] holds everything that [from] holds, and [member]'s own journal just as it is in [from]. */
    @Throws(IOException::class)
    fun move(from: SyncFolder, to: SyncFolder, member: String, now: () -> Long) {
        if (!to.ensureWritable()) throw IOException("The folder cannot be written")
        // The second time tidies up by what each side learned the first time.
        repeat(2) { exchange(from, to, now) }
        // The rules between devices go by who lives where, and right now this member lives in both. Its journal must go on without a gap.
        for (e in from.inventory()) {
            if (e.kind != 'j' || from.memberOf('j', e.name) != member) continue
            val source = from.fileFor('j', e.name)!!
            val target = to.fileFor('j', e.name)!!
            if (target.length() == source.length()) continue
            val temp = File(target.parentFile, ".incoming-${e.name}")
            source.copyTo(temp, overwrite = true)
            to.finishCopy('j', e.name, temp, source.length())
        }
    }

    private fun exchange(a: SyncFolder, b: SyncFolder, now: () -> Long) {
        val toB = PipedOutputStream(); val inB = PipedInputStream(toB, 1 shl 16)
        val toA = PipedOutputStream(); val inA = PipedInputStream(toA, 1 shl 16)
        var failure: Exception? = null
        val other = Thread({
            try { DeviceExchange(b, "", now).run(false, inB, toA) } catch (e: Exception) { failure = e } finally { toA.close(); inB.close() }
        }, "eevdf-folder-move").apply { start() }
        try {
            DeviceExchange(a, "", now).run(true, inA, toB)
        } catch (e: IOException) {
            toB.close(); inA.close(); other.join()
            throw failure ?: e
        }
        toB.close()
        other.join()
        failure?.let { throw it }
    }
}
