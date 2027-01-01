package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What others may ask about the places of a task (7.98.13), and the only file of the `hardlink/` folder that they may use. */
object HardlinkPlug {
    /** Where is each task shown? One question for a whole list. (7.98.20) */
    val READ = Socket<HardlinkTree, HardlinkPlaces>(Address("task-links", "hardlink", "hardlink.read"), ifBroken = HardlinkPlaces(false, emptyList()))

    /** Which groups are above a place? One question for many places. (7.98.21) */
    val PATH = Socket<PathQuestion, PathAnswer>(Address("task-links", "hardlink", "path.read"), ifBroken = PathAnswer(false, emptyList()))

    /** Which tasks have no place that is shown, because the groups of all of them are hidden? (7.98.22) */
    val SHOWN = Socket<ShownQuestion, ShownAnswer>(Address("task-links", "hardlink", "shown.read"), ifBroken = ShownAnswer(false, emptySet()))

    /** May a task be in these groups? */
    val CHECK = Socket<HardlinkCheck, HardlinkAnswer>(Address("task-links", "hardlink", "hardlink.check"), ifBroken = HardlinkAnswer(false, emptyMap()))

    /** Which tasks must go to the top list, because their homes make a loop that nothing shows? (7.98.14) */
    val SELECT = Socket<HomeLoops, LoopAnswer>(Address("task-links", "hardlink", "home.select"), ifBroken = LoopAnswer(false, emptyList()))
}

/** One place: [task] is shown in [group], null for the top list. A home and a hardlink are the same here. */
class TaskPlace(val task: String, val group: String?)

/** An extra place of [task] in [group]. */
class Hardlink(val id: String, val task: String, val group: String)

/** [homes]: the home of every task of the list. */
class HardlinkTree(val homes: List<TaskPlace>, val hardlinks: List<Hardlink>) {
    override fun toString() = "${homes.size} tasks, ${hardlinks.size} hardlinks"
}

/** Where [task] is shown: in [group], null for the top list. [hardlink]: the id of the hardlink that shows it there, null for its home. */
class ShownPlace(val task: String, val group: String?, val hardlink: String?)

/** [places]: the homes in the order of the question, then the hardlinks. Not [known]: the box did not answer, so each task is at its home only. */
class HardlinkPlaces(val known: Boolean, val places: List<ShownPlace>) {
    override fun toString() = if (known) "${places.size} places" else "unknown"
}

/** [task] as it is shown through [hardlink], which is its own or that of a group above it; null: at its home. */
data class PathStart(val task: String, val hardlink: String?)

/** [homes]: the home of every task. */
class PathQuestion(val homes: List<TaskPlace>, val hardlinks: List<Hardlink>, val starts: List<PathStart>) {
    override fun toString() = "${starts.size} places among ${homes.size} tasks"
}

/** [groups]: the nearest first. [toTop]: the way ends in the top list, not at a group that is not in the question. [through]: it leads through the hardlink of the start. */
class GroupPath(val groups: List<String>, val toTop: Boolean, val through: Boolean)

/** [paths]: one for each start, in the same order. Not [known]: the box did not answer, so nothing may be stored that follows from it. */
class PathAnswer(val known: Boolean, val paths: List<GroupPath>) {
    override fun toString() = if (known) "${paths.size} paths" else "unknown"
}

/** [homes]: the home of every task. [away]: the tasks that are hidden at all their places for a reason of their own: asleep, or waiting for a slot. */
class ShownQuestion(val homes: List<TaskPlace>, val hardlinks: List<Hardlink>, val away: Set<String>) {
    override fun toString() = "${away.size} away among ${homes.size} tasks"
}

/** [held]: every place of these is in a hidden group; one of them may be away too. Not [known]: the box did not answer, so nothing may be stored that follows from it. */
class ShownAnswer(val known: Boolean, val held: Set<String>) {
    override fun toString() = if (known) "${held.size} held" else "unknown"
}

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
