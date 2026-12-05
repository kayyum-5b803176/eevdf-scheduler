package com.eevdf.capabilities.userlink

import com.eevdf.kernel.eventbus.CardSpec

/**
 * One Android user's end of the cross-user link: publish my own snapshot, read the others', carry commands.
 * Pure — no bus, no coroutines, no Android; [UserLinkController] drives it and [LinkStore] is the only seam.
 *
 * Single writer per value: this class only ever writes [LinkCodec.key] of [myUserId]. A command for another user is
 * written into MY value and stays there until that user's value acknowledges it (or [COMMAND_TTL_MS] passes), so no
 * two users ever read-modify-write the same value.
 */
internal class LinkEngine(
    private val store: LinkStore,
    private val myUserId: Int,
    private val name: () -> String,
    private val now: () -> Long,
) {
    private val lock = Any()

    private var cards: List<LinkCard> = emptyList()
    private var foreground = false
    private var lastRunAt = 0L
    private var claim: LinkClaim? = null
    private var shared: List<CardSpec> = emptyList()
    /** False between [unregister] and [resume]: a look or a write already under way must not put me back in the registry. */
    private var active = true
    private val outbox = ArrayList<LinkCommand>()
    /** Ids of commands addressed to me that I already carried out (newest last), written into my value as acks. */
    private val acks = ArrayList<String>()
    private var rev = 0L
    private var counter = 0L

    @Volatile var lastPublishAt = 0L
        private set

    val lastError: String? get() = store.lastError

    init {
        // After a restart the acks written before it are still in my value: do not carry those commands out twice.
        LinkCodec.decode(myUserId, store.get(LinkCodec.key(myUserId)))?.let {
            acks.addAll(it.acks)
            rev = it.rev
        }
    }

    /** True when there is something this user has to keep refreshing (a card it owns, or a command not yet answered). */
    fun hasLiveContent(): Boolean = synchronized(lock) { cards.isNotEmpty() || outbox.isNotEmpty() || shared.isNotEmpty() }

    fun setCards(newCards: List<LinkCard>) = synchronized(lock) { cards = newCards }

    /** Who I am for the ring order. Returns true when it differs from what my last snapshot said (so it is worth writing). */
    fun setPresence(isForeground: Boolean, lastRun: Long): Boolean = synchronized(lock) {
        val changed = isForeground != foreground || lastRun != lastRunAt
        foreground = isForeground
        lastRunAt = lastRun
        changed
    }

    fun setClaim(newClaim: LinkClaim?) = synchronized(lock) { claim = newClaim }

    /** The cards my own screens and capabilities show, for the others. Returns true when they differ from what is set. */
    fun setShared(cards: List<CardSpec>): Boolean = synchronized(lock) {
        val changed = cards != shared
        shared = cards
        changed
    }

    val currentClaim: LinkClaim? get() = synchronized(lock) { claim }

    /** Takes me out of the registry (the switch went off): the others stop counting me when they rank. */
    fun unregister(): Boolean = synchronized(lock) {
        active = false
        val ids = LinkCodec.parseRegistry(store.get(LinkCodec.REGISTRY_KEY))
        myUserId !in ids || store.put(LinkCodec.REGISTRY_KEY, LinkCodec.formatRegistry(ids - myUserId))
    }

    /** Adds a command for [toUser]; call [publish] afterwards. */
    fun send(toUser: Int, action: String, arg: String = ""): LinkCommand = synchronized(lock) {
        val t = now()
        LinkCommand(id = "$myUserId-$t-${counter++}", to = toUser, action = action, at = t, arg = arg).also { outbox.add(it) }
    }

    /** The switch went on again. */
    fun resume() = synchronized(lock) { active = true }

    /** Takes back a command nobody carried out yet (the sender decided not to wait any longer). */
    fun withdraw(id: String) = synchronized(lock) { outbox.removeAll { it.id == id } }

    /**
     * Makes sure I am in the registry of users. Two users registering at the same moment can overwrite each other's
     * entry (the registry is one value), so every user re-checks it on every look; it settles within a poll or two.
     * False when the settings refused.
     */
    fun ensureRegistered(): Boolean = synchronized(lock) {
        if (!active) return true
        val ids = LinkCodec.parseRegistry(store.get(LinkCodec.REGISTRY_KEY))
        myUserId in ids || store.put(LinkCodec.REGISTRY_KEY, LinkCodec.formatRegistry(ids + myUserId))
    }

    /** Writes my snapshot (and registers me). False when the settings refused. */
    fun publish(): Boolean = synchronized(lock) {
        if (!active) return true
        if (!ensureRegistered()) return false
        val t = now()
        val snapshot = LinkSnapshot(
            userId = myUserId, name = name(), rev = ++rev, sentAt = t,
            cards = cards, commands = outbox.toList(), acks = acks.takeLast(MAX_ACKS),
            foreground = foreground, lastRunAt = lastRunAt, claim = claim, shared = shared,
        )
        val ok = store.put(LinkCodec.key(myUserId), LinkCodec.encode(snapshot))
        if (ok) lastPublishAt = t
        ok
    }

    /** True when another user is registered, whether or not its snapshot has been written yet. */
    fun hasOtherUsers(): Boolean = LinkCodec.parseRegistry(store.get(LinkCodec.REGISTRY_KEY)).any { it != myUserId }

    /** Reads every other registered user's snapshot. Damaged or missing values are skipped. */
    fun readOthers(): List<LinkSnapshot> =
        LinkCodec.parseRegistry(store.get(LinkCodec.REGISTRY_KEY))
            .filter { it != myUserId }
            .mapNotNull { LinkCodec.decode(it, store.get(LinkCodec.key(it))) }

    /** A snapshot that has not been refreshed for this long is treated as gone (its process was probably killed). */
    fun isLive(s: LinkSnapshot): Boolean = now() - s.sentAt <= STALE_MS

    /**
     * Drops what the others have answered or what is too old, and returns the commands addressed to me that are new.
     * Returns true in [Result.outboxChanged] when my own value should be rewritten.
     */
    fun absorb(others: List<LinkSnapshot>): Result = synchronized(lock) {
        val t = now()
        val before = outbox.size
        outbox.removeAll { c ->
            t - c.at > COMMAND_TTL_MS || others.any { it.userId == c.to && c.id in it.acks }
        }
        val incoming = ArrayList<Pair<Int, LinkCommand>>()
        for (o in others) for (c in o.commands) {
            if (c.to == myUserId && c.id !in acks && t - c.at <= COMMAND_TTL_MS) incoming.add(o.userId to c)
        }
        Result(incoming, outboxChanged = outbox.size != before)
    }

    /** I carried out (or deliberately ignored) command [id]: acknowledge it in my next snapshot. */
    fun markApplied(id: String) = synchronized(lock) {
        if (id !in acks) {
            acks.add(id)
            while (acks.size > MAX_ACKS * 2) acks.removeAt(0)
        }
    }

    internal data class Result(val incoming: List<Pair<Int, LinkCommand>>, val outboxChanged: Boolean)

    companion object {
        const val STALE_MS = 90_000L
        const val COMMAND_TTL_MS = 30_000L
        const val MAX_ACKS = 20
    }
}
