package com.eevdf.capabilities.multidevicesync.logic

import java.io.File

/**
 * Multiuser ping: the pure part. No Android, no coroutines — everything here runs in a JVM unit test.
 *
 * A ping is one small row per sender in the table `shared_ping`, an ordinary table created by [PingState.ensure]
 * (called from `SharedState.ensure`, before the sync engine looks at the schema). The sync engine therefore carries it
 * like any other change: the sender overwrites its own row, the other users merge it. Each receiver keeps its own
 * private [PingLog] of what it saw; the log is NOT in the database and is never synced.
 *
 * Why one row per sender and not one row per ping: the journal stays small whatever the interval, and the sequence
 * number is enough for a receiver to tell that it did not see every ping ("missed #10–#11").
 */

/** One sender's latest ping, as stored in `shared_ping`. */
internal data class PingRow(
    /** The sender's sync member id (one per Android user). */
    val member: String,
    /** "Model · user N", as shown to people. */
    val name: String,
    /** The phone the sender lives on (the sync folder's device id), or null when unknown. */
    val phone: String?,
    val seq: Long,
    val sentAt: Long,
    /** False once the sender stopped; [seq] and [sentAt] then describe the stop. */
    val running: Boolean,
)

/** The SQL for `shared_ping`. */
internal class PingState(private val db: SyncDb) {

    fun rows(): List<PingRow> = db.queryRows(
        "SELECT member, name, phone, seq, sentAt, running FROM shared_ping ORDER BY member"
    ).map { r ->
        PingRow(
            member = r["member"].toString(),
            name = r["name"].toString(),
            phone = r["phone"]?.toString(),
            seq = (r["seq"] as Number).toLong(),
            sentAt = (r["sentAt"] as Number).toLong(),
            running = (r["running"] as Number).toLong() != 0L,
        )
    }

    fun own(member: String): PingRow? = rows().firstOrNull { it.member == member }

    /** Writes (replaces) this member's row. The sync triggers notice it in the same transaction. */
    fun write(row: PingRow) {
        db.exec(
            "INSERT OR REPLACE INTO shared_ping(member, name, phone, seq, sentAt, running) VALUES(?, ?, ?, ?, ?, ?)",
            listOf(row.member, row.name, row.phone, row.seq, row.sentAt, if (row.running) 1L else 0L)
        )
    }

    companion object {
        const val TABLE = "shared_ping"

        fun ensure(db: SyncDb) {
            db.exec(
                "CREATE TABLE IF NOT EXISTS shared_ping(member TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, " +
                    "phone TEXT, seq INTEGER NOT NULL, sentAt INTEGER NOT NULL, running INTEGER NOT NULL)"
            )
        }
    }
}

/** One line of the receiver's ping log. */
data class PingEntry(
    val kind: Kind,
    /** When this phone noticed it. */
    val atMs: Long,
    /** The sender's member id. */
    val member: String,
    val senderName: String,
    /** The ping number; for [Kind.MISSED] the first missing number. */
    val seq: Long,
    /** For [Kind.MISSED] the last missing number; otherwise equal to [seq]. */
    val seqTo: Long,
    /** When the sender wrote it (the sender's clock). */
    val sentAt: Long,
    /** [atMs] − [sentAt] when sender and receiver are the same phone (one clock); otherwise −1. */
    val delayMs: Long,
    /** "app open" or "app in background" on the receiving side at that moment. */
    val receiverState: String,
) {
    enum class Kind { RECEIVED, MISSED, STOPPED }

    internal fun toLine(): String = listOf(
        kind.name, atMs, member, clean(senderName), seq, seqTo, sentAt, delayMs, clean(receiverState)
    ).joinToString("\t")

    companion object {
        private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

        internal fun fromLine(line: String): PingEntry? {
            val p = line.split('\t')
            if (p.size < 9) return null
            return try {
                PingEntry(
                    kind = Kind.valueOf(p[0]),
                    atMs = p[1].toLong(), member = p[2], senderName = p[3],
                    seq = p[4].toLong(), seqTo = p[5].toLong(), sentAt = p[6].toLong(),
                    delayMs = p[7].toLong(), receiverState = p[8],
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** Where the log is kept between runs. A file on the phone; memory in tests. */
internal interface PingLogStore {
    fun read(): List<String>
    fun write(lines: List<String>)
}

internal class FilePingLogStore(private val file: File) : PingLogStore {
    override fun read(): List<String> = try {
        if (file.exists()) file.readLines() else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    /** Written to a temporary file and renamed, so a cut-off write never leaves a torn log. */
    override fun write(lines: List<String>) {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(lines.joinToString("\n"))
            if (!tmp.renameTo(file)) {
                file.writeText(lines.joinToString("\n"))
                tmp.delete()
            }
        } catch (_: Exception) {
            // The log is a convenience; never let it break a ping.
        }
    }
}

internal class MemoryPingLogStore : PingLogStore {
    var lines: List<String> = emptyList()
    override fun read(): List<String> = lines
    override fun write(lines: List<String>) { this.lines = lines }
}

/**
 * The receiver's private log: newest first, capped. Clearing it remembers WHEN, so rows that were already there are
 * not logged again as if they were new (a sender that was killed keeps a stale "running" row for good).
 */
internal class PingLog(private val store: PingLogStore, private val capacity: Int = CAPACITY) {

    private var clearedAt: Long = 0L
    private var entries: List<PingEntry> = emptyList()

    init {
        val lines = store.read()
        val head = lines.firstOrNull()
        val body = if (head != null && head.startsWith(CLEARED)) {
            clearedAt = head.removePrefix(CLEARED).trim().toLongOrNull() ?: 0L
            lines.drop(1)
        } else lines
        entries = body.mapNotNull(PingEntry::fromLine).take(capacity)
    }

    fun all(): List<PingEntry> = entries

    /** Adds [added] (given oldest first); the newest ends up first. */
    fun add(added: List<PingEntry>) {
        if (added.isEmpty()) return
        entries = (added.asReversed() + entries).take(capacity)
        save()
    }

    fun clear(now: Long) {
        entries = emptyList()
        clearedAt = now
        save()
    }

    private fun save() {
        val lines = entries.map { it.toLine() }
        store.write(if (clearedAt > 0L) listOf(CLEARED + clearedAt) + lines else lines)
    }

    /** The newest sender timestamp already logged (or cleared) for [member]. */
    fun lastSentAt(member: String): Long =
        maxOf(clearedAt, entries.filter { it.member == member }.maxOfOrNull { it.sentAt } ?: 0L)

    /** The newest entry of any kind for [member]. */
    fun lastEntry(member: String): PingEntry? = entries.firstOrNull { it.member == member }

    /** The newest ping actually received from [member]. */
    fun lastReceived(member: String): PingEntry? =
        entries.firstOrNull { it.member == member && it.kind == PingEntry.Kind.RECEIVED }

    companion object {
        const val CAPACITY = 200
        private const val CLEARED = "#cleared\t"
    }
}

/** What a receiver does with the rows it has just merged. */
internal object PingReceiver {

    /**
     * @param rows every row of `shared_ping`
     * @param me this user's member id (own row is never logged)
     * @param myPhone this phone's id, to know whether a sender shares this phone's clock
     * @param receiverState "app open" / "app in background"
     * @return the new log entries, oldest first (already NOT added to [log])
     */
    fun process(
        rows: List<PingRow>,
        me: String,
        myPhone: String?,
        now: Long,
        receiverState: String,
        log: PingLog,
    ): List<PingEntry> {
        val out = ArrayList<PingEntry>()
        for (row in rows.sortedBy { it.sentAt }) {
            if (row.member == me) continue
            if (row.sentAt <= log.lastSentAt(row.member)) continue // nothing new from this sender

            if (row.running) {
                val last = log.lastReceived(row.member)
                // A number lower than the last one means the sender started over: no gap to report.
                if (last != null && row.seq > last.seq + 1) {
                    out.add(
                        PingEntry(
                            kind = PingEntry.Kind.MISSED, atMs = now, member = row.member, senderName = row.name,
                            seq = last.seq + 1, seqTo = row.seq - 1, sentAt = row.sentAt - 1,
                            delayMs = -1L, receiverState = receiverState,
                        )
                    )
                }
                val sameClock = row.phone != null && row.phone == myPhone
                out.add(
                    PingEntry(
                        kind = PingEntry.Kind.RECEIVED, atMs = now, member = row.member, senderName = row.name,
                        seq = row.seq, seqTo = row.seq, sentAt = row.sentAt,
                        delayMs = if (sameClock) (now - row.sentAt).coerceAtLeast(0L) else -1L,
                        receiverState = receiverState,
                    )
                )
            } else if (log.lastEntry(row.member)?.kind == PingEntry.Kind.RECEIVED) {
                // Only worth a line if we had seen this sender running; an old stopped row is not news.
                out.add(
                    PingEntry(
                        kind = PingEntry.Kind.STOPPED, atMs = now, member = row.member, senderName = row.name,
                        seq = row.seq, seqTo = row.seq, sentAt = row.sentAt,
                        delayMs = -1L, receiverState = receiverState,
                    )
                )
            }
        }
        return out
    }
}
