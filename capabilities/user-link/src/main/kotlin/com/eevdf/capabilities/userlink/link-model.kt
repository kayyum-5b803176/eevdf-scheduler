package com.eevdf.capabilities.userlink

import com.eevdf.kernel.eventbus.CardButton
import com.eevdf.kernel.eventbus.CardKind
import com.eevdf.kernel.eventbus.CardSpec
import com.eevdf.kernel.eventbus.CardStrip
import com.eevdf.kernel.eventbus.CardTint
import com.eevdf.kernel.eventbus.StripState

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
 *     M|<id>|<toUser>|<action>|<at>|<arg>   (arg optional)
 *     A|<id>
 *     P|<foreground 0/1>|<lastRunAt>        who I am for the ring order (at most one)
 *     R|<at>|<taskName>                     "I am ringing this" (at most one)
 *     K|<id>|<kind>|<priority>|<clockEpochMs>|<ignoresHide 0/1>|<title>|<subtitle>|<clockText>|<strip states>|<blinkSeg>|<blinkFast 0/1>
 *     B|<id>|<label>|<enabled 0/1>|<tint>|<textColor>|<longPressId>|<closeOnPress 0/1>      a button of the K line above it
 *
 * A reader skips record letters it does not know, so a value written by a newer build still reads in an older one.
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
    /** What the action needs: for "CARD" the card id, button id and long flag, for "RING" the wake to ring for. */
    val arg: String = "",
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
    /** Was this user the foreground user when it last wrote? Only a hint for the others: it can go stale. */
    val foreground: Boolean = false,
    /** The last time this user ran the timer (ms). 0 = never seen. */
    val lastRunAt: Long = 0L,
    /** "I am ringing [LinkClaim.taskName]": tells the other users to stay silent. */
    val claim: LinkClaim? = null,
    /** Every card this user's own screens and capabilities are showing, for the other users to show and press. */
    val shared: List<CardSpec> = emptyList(),
)

/** One user saying it rings an alarm, so the others of the phone do not. */
internal data class LinkClaim(val taskName: String, val at: Long)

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
            if (m.arg.isNotEmpty()) append('|').append(esc(m.arg))
        }
        for (a in s.acks) append("\nA|").append(esc(a))
        append("\nP|").append(if (s.foreground) 1 else 0).append('|').append(s.lastRunAt)
        s.claim?.let { append("\nR|").append(it.at).append('|').append(esc(it.taskName)) }
        for (c in s.shared) {
            append("\nK|").append(esc(c.id)).append('|').append(c.kind.name).append('|').append(c.priority).append('|')
                .append(c.clockEpochMs).append('|').append(if (c.ignoresUserHide) 1 else 0).append('|')
                .append(esc(c.title)).append('|').append(esc(c.subtitle)).append('|').append(esc(c.clockText)).append('|')
                .append(c.strip.states.joinToString(",") { it.name }).append('|').append(c.strip.blinkSegment).append('|')
                .append(if (c.strip.blinkFast) 1 else 0)
            for (b in c.buttons) {
                append("\nB|").append(esc(b.id)).append('|').append(esc(b.label)).append('|').append(if (b.enabled) 1 else 0).append('|')
                    .append(b.tint?.name.orEmpty()).append('|').append(esc(b.textColorHex.orEmpty())).append('|')
                    .append(esc(b.longPressId.orEmpty())).append('|').append(if (b.closeOnPress) 1 else 0)
            }
        }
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
            var foreground = false
            var lastRunAt = 0L
            var claim: LinkClaim? = null
            val shared = ArrayList<CardSpec>()
            for (line in lines.drop(1)) {
                val p = line.split('|')
                when (p.firstOrNull()) {
                    "C" -> if (p.size == 4) cards.add(LinkCard(unesc(p[1]), unesc(p[3]), p[2].toLong()))
                    "M" -> if (p.size == 5 || p.size == 6) {
                        commands.add(LinkCommand(unesc(p[1]), p[2].toInt(), unesc(p[3]), p[4].toLong(), if (p.size == 6) unesc(p[5]) else ""))
                    }
                    "A" -> if (p.size == 2) acks.add(unesc(p[1]))
                    "P" -> if (p.size == 3) { foreground = p[1] == "1"; lastRunAt = p[2].toLong() }
                    "R" -> if (p.size == 3) claim = LinkClaim(unesc(p[2]), p[1].toLong())
                    "K" -> if (p.size == 12) {
                        val kind = CardKind.values().firstOrNull { it.name == p[2] }
                        if (kind != null) {
                            val states = p[9].split(',').filter { it.isNotEmpty() }.mapNotNull { n -> StripState.values().firstOrNull { it.name == n } }
                            shared.add(
                                CardSpec(
                                    id = unesc(p[1]), kind = kind, priority = p[3].toInt(), title = unesc(p[6]), subtitle = unesc(p[7]),
                                    clockEpochMs = p[4].toLong(), clockText = unesc(p[8]),
                                    strip = CardStrip(states, p[10].toInt(), p[11] == "1"),
                                    buttons = emptyList(), ignoresUserHide = p[5] == "1",
                                ),
                            )
                        }
                    }
                    "B" -> if (p.size == 8 && shared.isNotEmpty()) {
                        val last = shared.removeAt(shared.size - 1)
                        val button = CardButton(
                            id = unesc(p[1]), label = unesc(p[2]), enabled = p[3] == "1",
                            tint = CardTint.values().firstOrNull { it.name == p[4] },
                            textColorHex = unesc(p[5]).ifEmpty { null }, longPressId = unesc(p[6]).ifEmpty { null },
                            closeOnPress = p[7] == "1",
                        )
                        shared.add(last.copy(buttons = last.buttons + button))
                    }
                }
            }
            LinkSnapshot(
                userId, unesc(head[3]), head[1].toLong(), head[2].toLong(), cards, commands, acks,
                foreground, lastRunAt, claim, shared,
            )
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
