package com.eevdf.capabilities.userlink

/**
 * The wire format of the cross-user link: what one Android user publishes about itself in ONE global-setting value
 * (`eevdf_link_u<androidUserId>`). Pure Kotlin, no Android — runs in a JVM test.
 *
 * Each user writes only its own value, so two users never overwrite each other. A user states (a) the cards it owns,
 * (b) the commands it wants another user to carry out, and (c) the ids of the commands addressed to it that it has
 * already carried out (acks), which lets the sender drop them.
 *
 * Text format, one record per line, fields separated by `|` (a `|`, `%` or line break inside a field is escaped):
 *
 *     v1|<rev>|<sentAt>|<name>
 *     C|<kind>|<sinceMs>|<title>
 *     M|<id>|<toUser>|<action>|<at>
 *     A|<id>
 */
internal data class LinkCard(
    /** "ALARM" today. */
    val kind: String,
    val title: String,
    /** When it started (ms, the phone's one clock): the viewer's card counts up from here by itself. */
    val sinceMs: Long,
)

/** A request from one user to another. [action] is "STOP_ALARM" today. */
internal data class LinkCommand(
    val id: String,
    val to: Int,
    val action: String,
    val at: Long,
)

internal data class LinkSnapshot(
    val userId: Int,
    val name: String,
    /** Counts up with every write; lets a reader tell a rewrite from the same value. */
    val rev: Long,
    /** When this was written. A viewer treats a snapshot that stopped being refreshed as gone. */
    val sentAt: Long,
    val cards: List<LinkCard>,
    val commands: List<LinkCommand>,
    val acks: List<String>,
)

internal object LinkCodec {
    const val REGISTRY_KEY = "eevdf_link_users"
    private const val PREFIX = "eevdf_link_u"
    private const val VERSION = "v1"

    fun key(userId: Int) = "$PREFIX$userId"

    fun encode(s: LinkSnapshot): String = buildString {
        append(VERSION).append('|').append(s.rev).append('|').append(s.sentAt).append('|').append(esc(s.name))
        for (c in s.cards) append("\nC|").append(esc(c.kind)).append('|').append(c.sinceMs).append('|').append(esc(c.title))
        for (m in s.commands) {
            append("\nM|").append(esc(m.id)).append('|').append(m.to).append('|').append(esc(m.action)).append('|').append(m.at)
        }
        for (a in s.acks) append("\nA|").append(esc(a))
    }

    /** Null for anything that is not a well-formed v1 value (damaged, other version, empty). */
    fun decode(userId: Int, value: String?): LinkSnapshot? {
        if (value.isNullOrBlank()) return null
        val lines = value.split('\n')
        val head = lines.first().split('|')
        if (head.size != 4 || head[0] != VERSION) return null
        return try {
            val cards = ArrayList<LinkCard>()
            val commands = ArrayList<LinkCommand>()
            val acks = ArrayList<String>()
            for (line in lines.drop(1)) {
                val p = line.split('|')
                when (p.firstOrNull()) {
                    "C" -> if (p.size == 4) cards.add(LinkCard(unesc(p[1]), unesc(p[3]), p[2].toLong()))
                    "M" -> if (p.size == 5) commands.add(LinkCommand(unesc(p[1]), p[2].toInt(), unesc(p[3]), p[4].toLong()))
                    "A" -> if (p.size == 2) acks.add(unesc(p[1]))
                }
            }
            LinkSnapshot(userId, unesc(head[3]), head[1].toLong(), head[2].toLong(), cards, commands, acks)
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun parseRegistry(value: String?): Set<Int> =
        value.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it >= 0 }.toSortedSet()

    fun formatRegistry(ids: Set<Int>) = ids.sorted().joinToString(",")

    private fun esc(s: String) = buildString {
        for (ch in s) when (ch) {
            '%' -> append("%25")
            '|' -> append("%7C")
            '\n' -> append("%0A")
            '\r' -> append("%0D")
            else -> append(ch)
        }
    }

    private fun unesc(s: String): String {
        if ('%' !in s) return s
        return s.replace("%7C", "|").replace("%0A", "\n").replace("%0D", "\r").replace("%25", "%")
    }
}

/** Where the values live: the phone's global settings on a phone, a map in tests. */
internal interface LinkStore {
    fun get(key: String): String?

    /** False when the write was refused; [lastError] says why. */
    fun put(key: String, value: String): Boolean

    val lastError: String?

    /** Null when this user may write; otherwise what to do about it (the exact adb command). */
    fun writeProblem(): String?

    /** Calls [onChange] whenever a global setting changes; returns the function that stops listening. */
    fun observe(onChange: () -> Unit): () -> Unit
}
