package com.eevdf.capabilities.multidevicesync

/**
 * The open links of this device, at most one per other device (7.75.0). Pure, so the rule below is tested without a radio.
 *
 * **Links never form a ring.** In a round both devices hold their sync lock and wait for each other. Three devices linked in a ring could
 * each wait for the next one, forever. So a device keeps at most ONE link to a device with a smaller id; links to devices with larger
 * ids are not limited. Such links always form a tree. Nothing is lost by it: changes are passed on along the tree.
 *
 * **Taking turns.** A device that asks while that one place is taken gets it once the present link is [turnMs] old; otherwise a device
 * whose only neighbour is linked elsewhere would stay cut off. The one that lost its place asks again in the same way.
 *
 * Both sides follow from the same rule: the device with the larger id is the one that says no.
 */
internal class LinkTable<T : Any>(private val turnMs: Long, private val now: () -> Long, private val isOpen: (T) -> Boolean, private val close: (T) -> Unit) {

    private class Entry<T>(val link: T, val device: String, val address: String, val dialer: String, val since: Long)

    private val entries = ArrayList<Entry<T>>()

    /**
     * May [link] to [device] stay? When both devices dialled at the same moment ([SAME_MOMENT_MS]), both keep the one dialled by the
     * smaller id, so they always agree which one survives. A device that dials again later has lost its end (Bluetooth went off and on
     * there), even if this side has not noticed yet: then the new link replaces the old one (7.75.2). Two users of one phone count as the
     * same device here: only the one in front has Bluetooth, so a link from the second one means the first is gone (7.86.0).
     */
    @Synchronized fun add(link: T, me: String, device: String, address: String, dialer: String): Boolean {
        entries.removeAll { !isOpen(it.link) }
        val same = entries.firstOrNull { phoneOf(it.device) == phoneOf(device) && it.link !== link }
        if (same != null && same.dialer < dialer && now() - same.since < SAME_MOMENT_MS) return false
        val taken = if (same == null && device < me) entries.firstOrNull { it.device < me } else null
        if (taken != null && now() - taken.since < turnMs) return false
        for (old in listOfNotNull(same, taken)) { entries.remove(old); close(old.link) }
        entries.add(Entry(link, device, address, dialer, now()))
        return true
    }

    /** True when [link] was one of the kept ones. */
    @Synchronized fun remove(link: T): Boolean = entries.removeAll { it.link === link }

    @Synchronized fun open(): List<T> = entries.filter { isOpen(it.link) }.map { it.link }

    @Synchronized fun openExcept(device: String): List<T> = entries.filter { isOpen(it.link) && it.device != device }.map { it.link }

    @Synchronized fun has(device: String?, address: String): Boolean =
        entries.any { isOpen(it.link) && (it.device == device || it.address.equals(address, ignoreCase = true)) }

    /** Dialling [device] would be refused: this device already has its one link to a smaller id. */
    @Synchronized fun wouldRefuse(me: String, device: String?): Boolean =
        device != null && device < me && entries.any { isOpen(it.link) && it.device < me && it.device != device }

    private companion object { const val SAME_MOMENT_MS = 10_000L }
}
