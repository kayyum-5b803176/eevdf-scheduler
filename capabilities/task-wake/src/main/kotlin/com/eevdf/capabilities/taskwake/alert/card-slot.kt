package com.eevdf.capabilities.taskwake

/**
 * The one card slot of the wake card (7.53.0), as a rule with no Android in it: a card takes the slot when it is empty, or when the
 * same card already holds it (a refresh); any other card is refused. Only the holder frees it. Reached only by `alert-wakes.kt`; it
 * is written under the [WakeState] lock and may be read by anyone.
 */
internal class CardSlot<K : Any> {
    @Volatile var held: K? = null
        private set

    /** True when [key] holds the slot afterwards. */
    fun take(key: K): Boolean {
        val now = held
        if (now != null && now != key) return false
        held = key
        return true
    }

    /** True when [key] held the slot and no longer does; false (and nothing changes) when another card, or none, holds it. */
    fun free(key: K): Boolean {
        if (held != key) return false
        held = null
        return true
    }
}
