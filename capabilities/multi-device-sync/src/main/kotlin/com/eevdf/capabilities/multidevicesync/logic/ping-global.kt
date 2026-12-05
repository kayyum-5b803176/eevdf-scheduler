package com.eevdf.capabilities.multidevicesync.logic

/**
 * Multiuser ping, second transport: the phone's global settings (`Settings.Global`).
 *
 * The sync-folder transport needs the shared SD card, which a background Android user cannot reach. Global settings
 * are one table for the whole phone, so every user sees the same value. Each sending user writes ONE small key of its
 * own (`eevdf_ping_u<androidUserId>`, a few dozen bytes) and adds its id to a tiny registry key, so a receiver knows
 * which keys to read without guessing user ids. Reading needs no permission; writing needs `WRITE_SECURE_SETTINGS`,
 * which can only be granted once per Android user over adb (see [GlobalPingStore.writeProblem]).
 *
 * Everything in this file is plain Kotlin and runs in a JVM test; [GlobalPingStore] is the only Android seam.
 */
internal interface GlobalPingStore {
    fun get(key: String): String?

    /** False when the write was refused; [lastError] then says why. */
    fun put(key: String, value: String): Boolean

    /** The error text of the last failed read or write, or null. */
    val lastError: String?

    /** Null when this user may write; otherwise what to do about it (the exact adb command). */
    fun writeProblem(): String?

    /** Calls [onChange] whenever a global setting changes; returns the function that stops listening. */
    fun observe(onChange: () -> Unit): () -> Unit
}

internal object GlobalPingCodec {
    const val REGISTRY_KEY = "eevdf_ping_users"
    private const val PREFIX = "eevdf_ping_u"
    private const val VERSION = "v1"

    /** Rows from this transport carry this phone marker: every user of the phone shares one clock. */
    const val DEVICE = "this-phone"

    fun key(userId: Int) = "$PREFIX$userId"

    /** The member id of a global-setting sender (kept apart from sync members, so their numbers never mix). */
    fun member(userId: Int) = "global:$userId"

    fun isGlobalMember(member: String) = member.startsWith("global:")

    /** `v1|seq|sentAt|running|name` — the name is last, so a `|` inside it is harmless. */
    fun encode(seq: Long, sentAt: Long, running: Boolean, name: String): String =
        "$VERSION|$seq|$sentAt|${if (running) 1 else 0}|${name.replace('\n', ' ').replace('\r', ' ')}"

    fun decode(userId: Int, value: String?): PingRow? {
        if (value.isNullOrBlank()) return null
        val p = value.split('|', limit = 5)
        if (p.size < 5 || p[0] != VERSION) return null
        return try {
            PingRow(
                member = member(userId), name = p[4], phone = DEVICE,
                seq = p[1].toLong(), sentAt = p[2].toLong(), running = p[3] == "1",
            )
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun parseRegistry(value: String?): Set<Int> =
        value.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it >= 0 }.toSortedSet()

    fun formatRegistry(ids: Set<Int>) = ids.sorted().joinToString(",")
}

/** One user's view of the global-setting ping: write own key, read everyone else's. */
internal class GlobalPingChannel(
    private val store: GlobalPingStore,
    private val myUserId: Int,
) {
    val lastError: String? get() = store.lastError

    /** Null when this user can send; otherwise the instruction to fix it. */
    fun problem(): String? = store.writeProblem()

    fun observe(onChange: () -> Unit): () -> Unit = store.observe(onChange)

    /** Writes this user's key (and registers this user). False if the settings refused. */
    fun send(seq: Long, sentAt: Long, running: Boolean, name: String): Boolean {
        val ids = GlobalPingCodec.parseRegistry(store.get(GlobalPingCodec.REGISTRY_KEY))
        if (myUserId !in ids &&
            !store.put(GlobalPingCodec.REGISTRY_KEY, GlobalPingCodec.formatRegistry(ids + myUserId))
        ) return false
        return store.put(GlobalPingCodec.key(myUserId), GlobalPingCodec.encode(seq, sentAt, running, name))
    }

    /** This user's own last row (so the numbers keep counting across runs). */
    fun own(): PingRow? = GlobalPingCodec.decode(myUserId, store.get(GlobalPingCodec.key(myUserId)))

    /** Every other registered user's row. */
    fun readOthers(): List<PingRow> =
        GlobalPingCodec.parseRegistry(store.get(GlobalPingCodec.REGISTRY_KEY))
            .filter { it != myUserId }
            .mapNotNull { GlobalPingCodec.decode(it, store.get(GlobalPingCodec.key(it))) }
}
