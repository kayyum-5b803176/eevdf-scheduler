package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Socket

/**
 * What every type of place must answer (7.98.23). Each type has its own folder, with its own rules; `place/` asks it here and knows nothing else
 * about it. No question has a default: a type that does not answer one does not build.
 *
 * A new type: a folder with its [PlaceKind] and its switch, one line in `kinds.kt`, in `links-start.kt`, and two in the manifest (`serves`, `switchCalls`); `KindsTest` says which is missing. The features (sleep,
 * the timer, Next) stay as they are. When features must know something new about places, it becomes a question here and in [Place].
 */
internal interface PlaceKind {
    /** Its places: a saved link, or found by a rule of its own. */
    fun places(tree: PlaceTree): List<Spot>

    /** See [Place.holds]. */
    val holds: Boolean

    /** See [Place.ownVrt]. */
    val ownVrt: Boolean

    /** See [Place.counts]. */
    val counts: Boolean
}

/** [task] in [group], shown by [link]. */
internal class Spot(val task: String, val group: String?, val link: String?)

internal class KindAnswer(val known: Boolean, val places: List<Place>) {
    override fun toString() = if (known) "${places.size} places" else "unknown"
}

/** The door of one type. */
internal class KindDoor(address: Address) {
    val socket = Socket<PlaceTree, KindAnswer>(address, ifBroken = KindAnswer(false, emptyList()))
}

/** Called by the switch of a type: [file] answers for [kind]. */
internal fun CoreRouter.answerKind(door: KindDoor, file: String, kind: PlaceKind) = answer(door.socket, file) { tree ->
    KindAnswer(true, kind.places(tree).map { Place(it.task, it.group, it.link, kind.holds, kind.ownVrt, kind.counts) })
}
