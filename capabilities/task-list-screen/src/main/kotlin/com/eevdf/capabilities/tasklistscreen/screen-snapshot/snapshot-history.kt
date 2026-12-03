package com.eevdf.capabilities.tasklistscreen.screensnapshot

/** The two tabs whose groups open and close. (The Completed tab has no groups to open.) */
enum class SnapshotTab { QUEUE, SCHEDULE }

/**
 * The open / closed state of the groups of ONE tab at one moment: [groups] maps a group's id to true when it
 * was open. Nothing else about the screen is kept — not the scroll position, the selected task or the drill-down.
 */
data class GroupStateSnapshot(val id: Long, val tab: SnapshotTab, val groups: Map<String, Boolean>) {
    /** Same tab, same groups in the same state. The id does not count: it only names the snapshot. */
    fun sameState(other: GroupStateSnapshot): Boolean = tab == other.tab && groups == other.groups
}

/**
 * The last [capacity] snapshots, oldest first. Pure: no Android, no clock of its own, no storage — so what it
 * promises can be tested without a phone.
 *
 *  • It keeps only DIFFERENT states: a snapshot whose tab and group states match one already held is
 *    discarded, and the caller is handed the id of the one already held.
 *  • When it is full, the oldest snapshot is dropped to make room for a new, different one.
 */
internal class SnapshotHistory(
    private val capacity: Int = DEFAULT_CAPACITY,
    initial: List<GroupStateSnapshot> = emptyList(),
) {
    private val items = ArrayList(initial.takeLast(capacity))

    /** What is held, oldest first. */
    fun all(): List<GroupStateSnapshot> = items.toList()

    /**
     * Keeps [groups] of [tab] as a snapshot and returns its id — or, when the same state is already held, stores
     * nothing and returns the id of the one held. [nowMs] only seeds the id; ids always grow.
     */
    fun add(tab: SnapshotTab, groups: Map<String, Boolean>, nowMs: Long): Long {
        items.firstOrNull { it.tab == tab && it.groups == groups }?.let { return it.id }
        val id = maxOf(nowMs, (items.maxOfOrNull { it.id } ?: 0L) + 1L)
        items += GroupStateSnapshot(id, tab, groups.toMap())
        while (items.size > capacity) items.removeAt(0)
        return id
    }

    fun get(id: Long): GroupStateSnapshot? = items.firstOrNull { it.id == id }

    /** Forgets snapshot [id] and returns it; null when it is not held. */
    fun remove(id: Long): GroupStateSnapshot? {
        val i = items.indexOfFirst { it.id == id }
        return if (i >= 0) items.removeAt(i) else null
    }

    /** The newest snapshot of [tab], or null. */
    fun latest(tab: SnapshotTab): GroupStateSnapshot? = items.lastOrNull { it.tab == tab }

    companion object {
        /** How many different states are kept. */
        const val DEFAULT_CAPACITY = 8
    }
}

/**
 * The text form of a [SnapshotHistory], for SharedPreferences. Separators are control characters that cannot
 * appear in a group id (ids are generated, never typed). A malformed record is skipped, never thrown.
 */
internal object SnapshotCodec {
    private const val RECORD = '\u001E'
    private const val FIELD = '\u001F'
    private const val PAIR = '\u001D'
    private const val KEY_VALUE = '\u001C'

    fun encode(all: List<GroupStateSnapshot>): String = all.joinToString(RECORD.toString()) { s ->
        val pairs = s.groups.entries.joinToString(PAIR.toString()) { (id, open) -> "$id$KEY_VALUE${if (open) 1 else 0}" }
        listOf(s.id.toString(), s.tab.name, pairs).joinToString(FIELD.toString())
    }

    fun decode(raw: String?): List<GroupStateSnapshot> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(RECORD).mapNotNull { record ->
            val f = record.split(FIELD)
            if (f.size != 3) return@mapNotNull null
            val id = f[0].toLongOrNull() ?: return@mapNotNull null
            val tab = runCatching { SnapshotTab.valueOf(f[1]) }.getOrNull() ?: return@mapNotNull null
            val groups = LinkedHashMap<String, Boolean>()
            if (f[2].isNotEmpty()) {
                for (pair in f[2].split(PAIR)) {
                    val kv = pair.split(KEY_VALUE)
                    if (kv.size != 2 || (kv[1] != "0" && kv[1] != "1")) return@mapNotNull null
                    groups[kv[0]] = kv[1] == "1"
                }
            }
            GroupStateSnapshot(id, tab, groups)
        }
    }
}
