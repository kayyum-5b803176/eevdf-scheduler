package com.eevdf.capabilities.settingsstorage.contract

/**
 * Value types that belong to the settings contract itself (not to the storage behind it), so a capability can
 * name them without reaching into `settingsstorage.state`.
 */

/** From where the [Hoist.level] is counted. */
enum class HoistDirection(val label: String) {
    /** From the top list down. */
    DOWN("down"),
    /** From the active task up. */
    UP("up");

    companion object {
        /** Unknown stored values fall back to the default rather than failing. */
        fun fromLabel(label: String?): HoistDirection = values().firstOrNull { it.label == label } ?: DOWN
    }
}

/**
 * How far an active deadline / realtime task hoists the groups that hold it, in the order of the Schedule tab. The task itself is always
 * at the top of its own list.
 *
 *   • [HoistDirection.DOWN] — every group on the way up is hoisted in its own list, except in the first [level] lists, counted from the
 *     top one. 0 hoists all the way (the default).
 *   • [HoistDirection.UP]   — only the nearest [level] groups are hoisted. 0 hoists none.
 *
 * Next and Auto on that tab follow the order that is shown.
 */
data class Hoist(val direction: HoistDirection, val level: Int) {

    /** How many lists beneath a row may hoist it. [listDepth]: the list the row is in, 0 for the top one. */
    fun reachAt(listDepth: Int): Int = when (direction) {
        HoistDirection.DOWN -> if (listDepth < level) 0 else Int.MAX_VALUE
        HoistDirection.UP   -> level
    }

    companion object { val LEVELS = 0..7 }
}

/** What happens to a task or group that is over its quota, in the order of the Schedule tab. Deadline and realtime stay on top in both. */
enum class OverQuota(val label: String) {
    /** Only the color and the numbers say so (the default). */
    ONLY_SHOWN("a"),
    /** It goes to the end of its own list until its quota is back. */
    TO_THE_END("b");

    companion object {
        /** Unknown stored values fall back to the default rather than failing. */
        fun fromLabel(label: String?): OverQuota = values().firstOrNull { it.label == label } ?: ONLY_SHOWN
    }
}

/**
 * Named window calibration profiles (Display settings → calibrate).
 *   FLOAT / MINI → compact mode ON (stat rows collapsed)
 *   NORMAL       → compact mode OFF (override multi-window fallback)
 */
enum class CalibrateProfile { FLOAT, NORMAL, MINI }
