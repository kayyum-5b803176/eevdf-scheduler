package com.eevdf.capabilities.taskstorage

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.TreeMap
import kotlin.math.abs

/**
 * Two devices met: at one moment the steady clock (time since start) of [a] showed [aElapsed] and that of [b] showed [bElapsed]; their
 * wall clocks showed [aAt] and [bAt]. Shared by sync, so a device that was not there can use it too (7.74.0).
 */
@Entity(tableName = "clock_match")
data class ClockMatch(
    @PrimaryKey val id: String,
    val a: String, val aBoot: Long, val aElapsed: Long, val aAt: Long,
    val b: String, val bBoot: Long, val bElapsed: Long, val bAt: Long,
    /** How far off the measurement can be, ms. */
    val errorMs: Long,
)

/** Which device a [Press.place] lives on: the profiles of one device share its clocks. Shared by sync. */
@Entity(tableName = "place_device")
data class PlaceDevice(@PrimaryKey val place: String, val device: String)

/**
 * One clock for the presses of all devices (7.74.0). Pure: the same presses and matches give the same times everywhere. The saved press
 * is never changed; only the calculation uses these times.
 *
 *  1. **Within a device** the steady clock shows when the wall clock was set by hand. The time most presses since that start agree on is
 *     the right one; a press made while the clock was wrong gets the time it would have had.
 *  2. **Between devices** everything follows the [reference] device. The difference is the one measured nearest in time, directly or
 *     through devices both have met. Below [SAME_MS] the clocks count as equal, so small measuring errors never move anything.
 *
 * A device that never met the others keeps its own time.
 */
internal class SharedClock(private val homes: Map<String, String>, matches: List<ClockMatch>, observations: Iterable<Tick>, private val reference: String?) {

    /** A place's wall clock and steady clock at one moment. */
    data class Tick(val place: String, val boot: Long, val elapsed: Long, val at: Long)

    /** One start of a device: how far the wall clock is ahead of the steady one, by steady time. */
    private class Boot {
        val base = TreeMap<Long, Long>()
        /** The moments when the wall clock was right; null while it was never set by hand. */
        var right: TreeMap<Long, Long>? = null

        fun fits(elapsed: Long, value: Long): Boolean {
            val near = nearest(base, elapsed) ?: return true
            return right == null && abs(near.value - value) <= allowed(elapsed - near.key)
        }

        fun settle() {
            class Group(var lastAt: Long, var last: Long) { val moments = TreeMap<Long, Long>() }
            val groups = ArrayList<Group>()
            for ((elapsed, value) in base) {
                val group = groups.lastOrNull { abs(it.last - value) <= allowed(elapsed - it.lastAt) } ?: Group(elapsed, value).also { groups += it }
                group.moments[elapsed] = value; group.lastAt = elapsed; group.last = value
            }
            right = if (groups.size < 2) null else groups.maxWith(compareBy({ it.moments.size }, { it.lastAt })).moments
        }

        fun wall(elapsed: Long, at: Long): Long {
            val good = right ?: return at
            return if (good[elapsed] == at - elapsed) at else elapsed + nearest(good, elapsed)!!.value
        }
    }

    private val boots = HashMap<Pair<String, Long>, Boot>()

    /** For each device: what to add to its right time, by that time. */
    private val shifts = HashMap<String, TreeMap<Long, Long>>()

    /** The most any time can move; 0 when all clocks agree. */
    val reach: Long

    init {
        for (t in observations) boot(device(t.place), t.boot).base[t.elapsed] = t.at - t.elapsed
        for (m in matches) {
            boot(m.a, m.aBoot).base.putIfAbsent(m.aElapsed, m.aAt - m.aElapsed)
            boot(m.b, m.bBoot).base.putIfAbsent(m.bElapsed, m.bAt - m.bElapsed)
        }
        boots.values.forEach { it.settle() }
        if (reference != null) spread(reference, matches)
        val own = boots.values.maxOfOrNull { b -> if (b.right == null) 0L else b.base.maxOf { (e, v) -> abs(b.wall(e, e + v) - (e + v)) } } ?: 0L
        reach = own + (shifts.values.maxOfOrNull { s -> s.values.maxOf { abs(it) } } ?: 0L)
    }

    /** From the reference outwards: whoever met a device that is already known becomes known. */
    private fun spread(from: String, matches: List<ClockMatch>) {
        val known = linkedSetOf(from)
        var edge = setOf(from)
        while (edge.isNotEmpty()) {
            val found = HashMap<String, TreeMap<Long, Long>>()
            for (m in matches.sortedBy { it.id }) {
                val aAt = boot(m.a, m.aBoot).wall(m.aElapsed, m.aAt)
                val bAt = boot(m.b, m.bBoot).wall(m.bElapsed, m.bAt)
                if (m.a in edge && m.b !in known) found.getOrPut(m.b) { TreeMap() }[bAt] = aAt + shift(m.a, aAt) - bAt
                if (m.b in edge && m.a !in known) found.getOrPut(m.a) { TreeMap() }[aAt] = bAt + shift(m.b, bAt) - aAt
            }
            for ((device, points) in found) shifts[device] = points.mapValuesTo(TreeMap()) { (_, v) -> if (abs(v) < SAME_MS) 0L else v }
            known += found.keys
            edge = found.keys
        }
    }

    private fun shift(device: String, at: Long): Long = shifts[device]?.let { nearest(it, at)?.value } ?: 0L

    fun device(place: String): String = homes[place] ?: place

    private fun boot(device: String, number: Long) = boots.getOrPut(device to number) { Boot() }

    /** The shared time of a press. */
    fun of(press: Press): Long {
        val device = device(press.place)
        val at = boot(device, press.boot).wall(press.elapsed, press.at)
        return at + shift(device, at)
    }

    /** What a place's wall clock [now] is in shared time. */
    fun now(place: String, now: Long): Long = now + shift(device(place), now)

    /** Takes in a new press. False when it shows a clock that was set by hand: then everything must be worked out again. */
    fun learn(press: Press): Boolean {
        val boot = boot(device(press.place), press.boot)
        val value = press.at - press.elapsed
        // Two presses in the same millisecond read their two clocks a moment apart.
        boot.base[press.elapsed]?.let { if (abs(it - value) <= allowed(0)) return true }
        if (!boot.fits(press.elapsed, value)) return false
        boot.base[press.elapsed] = value
        return true
    }

    companion object {
        /** Clocks closer than this are the same clock. */
        const val SAME_MS = 1_000L

        /** A steady clock may run a little fast or slow; more than this in between means somebody set the wall clock. */
        private fun allowed(between: Long): Long = 2_000L + abs(between) / 10_000L

        private fun nearest(map: TreeMap<Long, Long>, key: Long): Map.Entry<Long, Long>? {
            val down = map.floorEntry(key) ?: return map.ceilingEntry(key)
            val up = map.ceilingEntry(key) ?: return down
            return if (key - down.key <= up.key - key) down else up
        }
    }
}
