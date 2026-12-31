package com.eevdf.capabilities.taskstorage

import android.util.Log
import androidx.room.withTransaction
import com.eevdf.capabilities.taskscheduling.RunEnd
import com.eevdf.capabilities.taskscheduling.VrtPlace
import com.eevdf.capabilities.taskscheduling.askVrt
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.network.Port

/**
 * Keeps the VRT of every task and hardlink (7.97.0). One job, one writer. The truth is the runs, which come from the presses, and the
 * moves; the stored VRT is only their result. So nobody reports a run, no run is missed, and a VRT that was damaged is put right the next
 * time a table changes. The math is asked of `task-scheduling`'s `fair/` folder.
 *
 * All of it happens inside a save, and those come one after the other, so [settled] needs no lock.
 */
internal class VrtAccount(private val db: TaskDatabase, private val port: Port, private val clock: Clock) {

    private val dao = db.vrtDao()

    /** The places as they were left here. */
    private val settled = HashMap<String, Pair<PlaceRow, MovesRow>>()

    fun watch() = dao.watch()

    /**
     * Works out every place that is not as it was left, and those of the [ran] tasks and groups. [everything]: all of them, and a place
     * without a first VRT gets the stored one.
     */
    suspend fun settle(ran: Set<String>, everything: Boolean) {
        val changed = db.withTransaction {
            val now = clock.nowEpochMillis()
            if (everything) dao.forgetGone(now - KEEP_MS)
            val places = dao.places()
            var known = dao.moves().associateBy { it.place }
            val fresh = places.mapNotNull { place ->
                val last = known[place.id]
                when {
                    // Only a guess: the real first one may still be on its way from another device. It has another id and an earlier time, so it wins.
                    last == null -> if (everything) row(place, MoveReason.BEGIN, now, now, place.vruntime) else null
                    last.weight != place.weight -> maxOf(now, last.lastAt + 1).let { row(place, MoveReason.WEIGHT, it, it, 0.0) }
                    else -> null
                }
            }
            if (fresh.isNotEmpty()) { dao.put(fresh); known = dao.moves().associateBy { it.place } }

            val open = places.filter { p -> known[p.id]?.let { everything || p.task in ran || settled[p.id] != p to it } == true }
            val vrt = ask(open) ?: return@withTransaction 0
            var written = 0
            for (place in open) {
                val right = vrt[place.id] ?: continue
                if (right != place.vruntime) { write(place, right); written++ }
                settled[place.id] = place.copy(vruntime = right) to known.getValue(place.id)
            }
            settled.keys.retainAll(places.mapTo(HashSet()) { it.id })
            written
        }
        if (changed > 0) {
            Log.i(TAG, "$changed VRTs changed")
            port.tellOrderChanged()
        }
    }

    /**
     * Puts [place] at [vrt] now, because of [reason]. [event]: see [MoveReason.id]. The runs so far are counted first, so none of them is lost
     * and none comes on top. False when nothing was changed.
     */
    suspend fun move(place: String, vrt: Double, reason: MoveReason, event: Long): Boolean = db.withTransaction {
        val row = dao.places().firstOrNull { it.id == place } ?: return@withTransaction false
        val id = reason.id(place, event)
        val before = dao.movesOf(listOf(place)).filter { it.id != id }
        val at = maxOf(clock.nowEpochMillis(), (before.maxOfOrNull { it.at } ?: 0L) + 1)
        val from = if (reason == MoveReason.BEGIN) 0.0 else (ask(listOf(row), before) ?: return@withTransaction false)[place]
        // A place that never got a first VRT begins here, whatever the reason.
        dao.put(listOf(if (from == null) row(row, MoveReason.BEGIN, 0L, at, vrt) else VrtMoveRow(id, place, at, vrt - from, row.weight, reason.word)))
        write(row, vrt)
        true
    }

    private fun row(place: PlaceRow, reason: MoveReason, event: Long, at: Long, shift: Double) =
        VrtMoveRow(reason.id(place.id, event), place.id, at, shift, place.weight, reason.word)

    private suspend fun write(place: PlaceRow, vrt: Double) =
        if (place.id == place.task) dao.setTask(place.id, vrt) else dao.setHardlink(place.id, vrt)

    private suspend fun ask(places: List<PlaceRow>, moves: List<VrtMoveRow>? = null): Map<String, Double>? {
        if (places.isEmpty()) return emptyMap()
        val byPlace = (moves ?: places.map { it.id }.chunked(500).flatMap { dao.movesOf(it) }).groupBy({ it.place }, { it.move() })
        val tasks = places.mapTo(HashSet()) { it.task }
        val runs = HashMap<String, MutableList<RunEnd>>()
        if (tasks.size <= FEW) for (id in tasks) runs[id] = dao.runsOf(id).mapTo(ArrayList()) { RunEnd(it.endAt, it.seconds) }
        else for (run in dao.allRuns()) for (id in run.groups.split(' ') + run.taskId) if (id in tasks) runs.getOrPut(id) { ArrayList() } += RunEnd(run.endAt, run.seconds)
        return port.askVrt(places.map { VrtPlace(it.id, runs[it.task].orEmpty(), byPlace[it.id].orEmpty()) })
    }

    private companion object {
        const val TAG = "Account"
        const val FEW = 8                          // for more tasks one look at all runs is faster
        const val KEEP_MS = 90L * 24 * 3_600_000
    }
}
