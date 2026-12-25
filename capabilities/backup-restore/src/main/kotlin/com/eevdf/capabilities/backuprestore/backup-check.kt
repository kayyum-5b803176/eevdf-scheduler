package com.eevdf.capabilities.backuprestore

import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipInputStream

/** Reads a finished backup file back and proves it holds what was put in (7.70.2). Pure JVM. */
object BackupCheck {

    fun crcOf(input: InputStream): Long = input.use {
        val crc = CRC32()
        val buffer = ByteArray(64 * 1024)
        while (true) { val n = it.read(buffer); if (n < 0) break; crc.update(buffer, 0, n) }
        crc.value
    }

    /** Throws with the reason when the zip is damaged, an entry is missing, or the database is not byte for byte the copy that was checked. */
    fun verify(zip: InputStream, databaseEntry: String, databaseCrc: Long, required: Set<String>) {
        val seen = HashSet<String>()
        ZipInputStream(zip.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val crc = CRC32()
                val buffer = ByteArray(64 * 1024)
                while (true) { val n = zis.read(buffer); if (n < 0) break; crc.update(buffer, 0, n) }
                seen += entry.name
                if (entry.name == databaseEntry) check(crc.value == databaseCrc) { "the database in the backup is not the one that was saved" }
            }
        }
        val missing = required - seen
        check(missing.isEmpty()) { "the backup is missing ${missing.sorted().joinToString()}" }
    }
}
