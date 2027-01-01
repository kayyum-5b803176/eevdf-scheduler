package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Plug

/**
 * The rules of hardlinks and symlinks (7.98.13); the page with all of them is docs/manual/LINK-RULES.md. Pure rules: it gets the places of the
 * tasks with each question, and `task-storage` keeps them.
 *
 *   place/      the rules for every type of place; the only folder that other capabilities ask (7.98.23)
 *   home/       the home of a task
 *   hardlink/   one more real place
 *   symlink/    an arrow to a task
 *
 * What every type must answer is in `place/kind-plug.kt`, and how to add one too.
 */
object TaskLinksManifest : CapabilityManifest {
    override val capabilityId = "task-links"
    override val shortName = "link"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()
    override val serves: Set<Address> = setOf(
        Address("task-links", "place", "group.give"),   // a socket: its reason why tasks are hidden
        Address("task-links", "place", "place.read"),   // a socket: where each task of a list is shown
        Address("task-links", "place", "path.read"),   // a socket: the groups above many places
        Address("task-links", "place", "shown.read"),   // a socket: which tasks are hidden with their groups
        Address("task-links", "place", "content.count"),   // a socket: how many groups and tasks are inside each group
        Address("task-links", "place", "place.check"),   // a socket: may a task be in these groups
        Address("task-links", "place", "home.select"),   // a socket: which tasks must go to the top list, because they are inside themselves
        Address("task-links", "home", "home.read"),   // a socket for place/: the homes
        Address("task-links", "hardlink", "hardlink.read"),   // a socket for place/: the places that hardlinks make
        Address("task-links", "symlink", "symlink.read"),   // a socket for place/: the places that symlinks make
    )

    /** `place/` asks every type. */
    override val switchCalls: Map<String, Set<Address>> = mapOf(
        "place" to setOf(Address("task-links", "home", "home.read"), Address("task-links", "hardlink", "hardlink.read"), Address("task-links", "symlink", "symlink.read")),
    )

    /** Why tasks are hidden (7.98.28): every group they are in is hidden. */
    override val plugs: List<Plug> = listOf(Plug("gate.hidden", "Group", call = Address("task-links", "place", "group.give")))

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No topics. Who asks a socket that does not answer gets "not known": then no task changes its group and no hardlink is made.
    }
}
