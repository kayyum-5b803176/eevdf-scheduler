package com.eevdf.capabilities.settingsstorage.contract

/**
 * Value types that belong to the settings contract itself (not to the storage behind it), so a capability can
 * name them without reaching into `settingsstorage.state`.
 */

/**
 * How far a deadline / realtime class "hoist" climbs on the Schedule tab.
 *
 *   • [SIBLING] — a DL/RT task only moves to the top of ITS OWN group. The group that holds it keeps the
 *     position its own class earns it among its own siblings (a plain fair group stays where EEVDF put it).
 *   • [ROOT]    — the hoist propagates up through every ancestor: a group that holds an active DL/RT
 *     descendant is hoisted at its own level too, and so is that group's parent, all the way to the top.
 *     Mirrors `TaskRepository.selectNextCgroup`, which already picks this way.
 */
enum class HoistLevel(val label: String) {
    SIBLING("sibling"),
    ROOT("root");

    companion object {
        /** Unknown / stale stored values fall back to [DEFAULT] rather than failing. */
        fun fromLabel(label: String?): HoistLevel = values().firstOrNull { it.label == label } ?: DEFAULT
        val DEFAULT = ROOT
    }
}

/**
 * Named window calibration profiles (Display settings → calibrate).
 *   FLOAT / MINI → compact mode ON (stat rows collapsed)
 *   NORMAL       → compact mode OFF (override multi-window fallback)
 */
enum class CalibrateProfile { FLOAT, NORMAL, MINI }
