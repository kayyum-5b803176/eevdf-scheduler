package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about the places of a task (7.98.13), and the only file of the `hardlink/` folder that they may use. */
object HardlinkPlug {
    /** May a task be in these groups? */
    val CHECK = Socket<HardlinkCheck, HardlinkAnswer>(Address("task-links", "hardlink", "hardlink.check"), ifBroken = HardlinkAnswer(false, emptyMap()))

    /** Which tasks must go to the top list, because their homes make a loop that nothing shows? (7.98.14) */
    val SELECT = Socket<HomeLoops, LoopAnswer>(Address("task-links", "hardlink", "home.select"), ifBroken = LoopAnswer(false, emptyList()))
}

/** One place: [task] is shown in [group], null for the top list. A home and a hardlink are the same here. */
class TaskPlace(val task: String, val group: String?)

/** [places]: all of them, also those of sleeping and finished tasks. When the home of [task] moves, without that home. [groups]: the ones asked about. */
class HardlinkCheck(val task: String, val groups: Collection<String>, val places: List<TaskPlace>) {
    override fun toString() = "${groups.size} groups, ${places.size} places"
}

/** [homes]: the home of every task. */
class HomeLoops(val homes: List<TaskPlace>) {
    override fun toString() = "${homes.size} homes"
}

/** [tasks]: one of each loop, on every device the same one. */
class LoopAnswer(val known: Boolean, val tasks: List<String>) {
    override fun toString() = if (known) "${tasks.size} loops" else "unknown"
}

/** Why a task may not be in a group. */
enum class Refusal {
    /** It is the group itself, or the group is somewhere inside it. */
    INSIDE_ITSELF,
    /** It is in that group already. */
    ALREADY_THERE,
    /** The hardlink box did not answer. */
    NOT_KNOWN,
}

/** [refused]: the groups it may not be in. Not [known]: the box did not answer, so the task stays where it is. */
class HardlinkAnswer(val known: Boolean, val refused: Map<String, Refusal>) {
    override fun toString() = if (known) "${refused.size} refused" else "unknown"
}
