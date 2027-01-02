package com.eevdf.capabilities.tasklinks

import com.eevdf.capabilities.logicgate.GatePlug
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/**
 * What others may ask about the places of a task, and the only file of this capability that they may use (7.98.23). A place is a place here, whether
 * it is a home, a hardlink or a symlink: who asks does not need to know the types, so a new type changes nothing for it.
 */
object PlacePlug {
    /** Its reason why tasks are hidden: every group they are in is hidden. */
    val GIVE = GatePlug.input(Address("task-links", "place", "group.give"))

    /** Where is each task shown? One question for a whole list. */
    val READ = Socket<PlaceTree, PlaceAnswer>(Address("task-links", "place", "place.read"), ifBroken = PlaceAnswer(false, emptyList()))

    /** Which groups are above a place? One question for many places. */
    val PATH = Socket<PathQuestion, PathAnswer>(Address("task-links", "place", "path.read"), ifBroken = PathAnswer(false, emptyList()))

    /** Which tasks have no place that is shown, because the groups of all of them are hidden? */
    val SHOWN = Socket<ShownQuestion, ShownAnswer>(Address("task-links", "place", "shown.read"), ifBroken = ShownAnswer(false, emptySet()))

    /** How many groups and tasks are inside each group? One question for a whole list. (7.98.24) */
    val COUNT = Socket<ContentQuestion, ContentAnswer>(Address("task-links", "place", "content.count"), ifBroken = ContentAnswer(false, emptyMap()))

    /** May a task be in these groups? */
    val CHECK = Socket<PlaceCheck, PlaceCheckAnswer>(Address("task-links", "place", "place.check"), ifBroken = PlaceCheckAnswer(false, emptyMap()))

    /** Which tasks must go to the top list, because their homes make a loop that nothing shows? */
    val SELECT = Socket<HomeLoops, LoopAnswer>(Address("task-links", "place", "home.select"), ifBroken = LoopAnswer(false, emptyList()))
}

/** The types of link that are saved. */
enum class LinkType { HARDLINK, SYMLINK }

/** A saved link: [task] in [group]. */
class Link(val type: LinkType, val id: String, val task: String, val group: String)

/** The home of [task]: the group it was made in, null for the top list. */
class TaskHome(val task: String, val group: String?)

/** What is saved: the home of every task of the list, and the links. Each type of place finds its places in it. */
class PlaceTree(val homes: List<TaskHome>, val links: List<Link>) {
    override fun toString() = "${homes.size} tasks, ${links.size} links"
}

/**
 * One place: [task] is shown in [group], null for the top list. [link]: the id of what shows it there, null for its home.
 *
 * What a place is, is said by these answers and not by its type. They have no default, so a new answer must be given by every type before the
 * app builds.
 */
class Place(
    val task: String, val group: String?, val link: String?,
    /** The task is really there: this place alone keeps it on screen, and it counts for "only once in a group" and "never inside itself". Not for an arrow. */
    val holds: Boolean,
    /** It has its own VRT, so it takes part in the order and the shares of that list. */
    val ownVrt: Boolean,
    /** It is one of the things in that group: the number on the group counts it. */
    val counts: Boolean,
)

/** [places]: the homes in the order of the question, then the others. Not [known]: the box did not answer, so each task is at its home only. */
class PlaceAnswer(val known: Boolean, val places: List<Place>) {
    override fun toString() = if (known) "${places.size} places" else "unknown"
}

/** [task] as it is shown through [link], which is its own or that of a group above it, or several of them ([Way]); null: at its home. */
data class PathStart(val task: String, val link: String?)

class PathQuestion(val tree: PlaceTree, val starts: List<PathStart>) {
    override fun toString() = "${starts.size} places among ${tree.homes.size} tasks"
}

/**
 * [groups]: the nearest first. [toTop]: the way ends in the top list, not at a group that is not in the question. [through]: it leads through
 * every link of the start. The first [toLink] groups are those up to the group of the last link that was used, itself too.
 */
class GroupPath(val groups: List<String>, val toTop: Boolean, val through: Boolean, val toLink: Int)

/** [paths]: one for each start, in the same order. Not [known]: the box did not answer, so nothing may be stored that follows from it. */
class PathAnswer(val known: Boolean, val paths: List<GroupPath>) {
    override fun toString() = if (known) "${paths.size} paths" else "unknown"
}

/** [away]: the tasks that are hidden at all their places for a reason of their own: asleep, or waiting for a slot. */
class ShownQuestion(val tree: PlaceTree, val away: Set<String>) {
    override fun toString() = "${away.size} away among ${tree.homes.size} tasks"
}

/** [held]: every place of these is in a hidden group; one of them may be away too. Not [known]: the box did not answer, so nothing may be stored that follows from it. */
class ShownAnswer(val known: Boolean, val held: Set<String>) {
    override fun toString() = if (known) "${held.size} held" else "unknown"
}

/** [groups]: which tasks are groups. [hidden]: for a link the places that are not shown inside it, a home by its task and another place by its link. */
class ContentQuestion(val tree: PlaceTree, val groups: Set<String>, val hidden: Map<String, Set<String>>) {
    override fun toString() = "${groups.size} groups among ${tree.homes.size} tasks"
}

/** At any depth. */
data class Content(val groups: Int, val tasks: Int)

/** [inside]: for a task as it is seen through a link, or null for none; what has nothing inside is not in it. */
class ContentAnswer(val known: Boolean, val inside: Map<PathStart, Content>) {
    override fun toString() = if (known) "${inside.size} counted" else "unknown"
}

/** [tree]: everything that is saved, also the sleeping and finished tasks. [moves]: the home of [task] goes there; otherwise it gets one more place. */
class PlaceCheck(val task: String, val groups: Collection<String>, val moves: Boolean, val tree: PlaceTree) {
    override fun toString() = "${groups.size} groups, $tree"
}

/** [homes]: the home of every task. */
class HomeLoops(val homes: List<TaskHome>) {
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
    /** The place box did not answer. */
    NOT_KNOWN,
}

/** [refused]: the groups it may not be in. Not [known]: the box did not answer, so the task stays where it is. */
class PlaceCheckAnswer(val known: Boolean, val refused: Map<String, Refusal>) {
    override fun toString() = if (known) "${refused.size} refused" else "unknown"
}
