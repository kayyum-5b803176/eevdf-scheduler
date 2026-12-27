package com.eevdf.capabilities.settingsstorage

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Multicast
import com.eevdf.kernel.network.Multicasts

object SettingsStorageManifest : CapabilityManifest {
    override val capabilityId = "settings-storage"
    override val shortName = "settings"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    override val serves: Set<Address> = setOf(
        Address("settings-storage", "merged-data.changed"),   // rows of the `setting` table came from another device or a backup (7.81.0)
    )
    override val multicastSubscribes: Set<Multicast> = setOf(Multicasts.MERGED_DATA_CHANGED)
    override val multicastPublishes: Set<Multicast> = setOf(Multicasts.SETTINGS_CHANGED)

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No-op: no event-bus (v1) topics. Screens read their settings through `contract` as a declared compile-time dependency, and
        // each accessor returns a documented default when a key is unset.
    }
}

/**
 * WHY THIS CAPABILITY EXISTS (design note):
 *
 * These six preference holders were previously `feature/shared/`, imported
 * directly by task-list-screen, settings-screens, alarm-ringer,
 * call-autoswitch, stats-screens and :app — a shared mutable substrate that
 * blocked every one of those capabilities from moving independently.
 *
 * Assigning each pref file to a single "owning" capability was considered and
 * rejected: settings-screens WRITES all of them while other capabilities READ
 * them, so any single-owner assignment immediately recreates a
 * capability-to-capability call in the opposite direction.
 *
 * Instead this follows the split already proven in Phase 2: task-storage
 * (persistent state) is a separate capability from task-list-screen (UI that
 * renders it). settings-storage is that same shape — the state layer —
 * and settings-screens becomes just one of its several consumers rather than
 * its owner.
 */
