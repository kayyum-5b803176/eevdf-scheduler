package com.eevdf.capabilities.foregroundservice

import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent

/**
 * Who currently needs the foreground service, and what each one shows. Pure
 * Kotlin (no Android types) so the rules are unit-tested on the JVM.
 *
 * Android allows exactly ONE notification to be bound to a foreground service,
 * so with several claims the OLDEST one is the [Snapshot.primary] (stable: updating
 * a claim never moves the service's notification to a different id). The
 * others are shown as ordinary notifications by `notification`; they stay
 * alive because the process does. When the primary leaves, the next oldest takes over.
 */
internal class ForegroundServiceRegistry {

    data class Snapshot(
        val primary: ForegroundServiceRequest?,
        val others: List<ForegroundServiceRequest>,
        val types: Set<ForegroundServiceType>,
        /** The most recently released claim; lets a service that Android started for a claim already gone still honour its startForeground() promise with REAL content. */
        val lastReleased: ForegroundServiceRequest?,
    )

    private val lock = Any()
    private val owners = LinkedHashMap<String, ForegroundServiceRequest>()
    private val announced = HashSet<String>()
    private val posted = HashMap<String, NotificationContent>()
    private var lastReleased: ForegroundServiceRequest? = null

    /** Adds or replaces a claim (keeping its age). Returns true if the owner was not held before. */
    fun put(request: ForegroundServiceRequest): Boolean = synchronized(lock) {
        val isNew = !owners.containsKey(request.ownerId)
        owners[request.ownerId] = request
        isNew
    }

    /** Releases a claim; returns what it held, or null if the owner held none. */
    fun remove(ownerId: String): ForegroundServiceRequest? = synchronized(lock) {
        val removed = owners.remove(ownerId) ?: return@synchronized null
        announced.remove(ownerId)
        posted.remove(ownerId)
        lastReleased = removed
        removed
    }

    /** Drops every claim; returns the owner ids that were held. */
    fun clear(): List<String> = synchronized(lock) {
        val ids = owners.keys.toList()
        owners.values.lastOrNull()?.let { lastReleased = it }
        owners.clear(); announced.clear(); posted.clear()
        ids
    }

    fun isEmpty(): Boolean = synchronized(lock) { owners.isEmpty() }

    fun contains(ownerId: String): Boolean = synchronized(lock) { owners.containsKey(ownerId) }

    fun snapshot(): Snapshot = synchronized(lock) {
        val all = owners.values.toList()
        Snapshot(
            primary = all.firstOrNull(),
            others = all.drop(1),
            types = all.map { it.type }.toSet(),
            lastReleased = lastReleased,
        )
    }

    /** True the first time it is called for a live claim (so STARTED is announced once). */
    fun markAnnounced(ownerId: String): Boolean = synchronized(lock) {
        owners.containsKey(ownerId) && announced.add(ownerId)
    }

    /** True if [content] differs from what was last posted for the owner (so unchanged content is not re-posted). */
    fun markPosted(ownerId: String, content: NotificationContent): Boolean = synchronized(lock) {
        if (!owners.containsKey(ownerId)) return@synchronized false
        if (posted[ownerId] == content) return@synchronized false
        posted[ownerId] = content
        true
    }

    /** The owner became the primary: its notification is now the service's, not a plain one. */
    fun forgetPosted(ownerId: String) = synchronized(lock) { posted.remove(ownerId); Unit }
}
