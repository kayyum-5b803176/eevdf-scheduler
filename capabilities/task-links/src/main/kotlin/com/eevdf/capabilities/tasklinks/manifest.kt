package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address

/**
 * The rules of hardlinks and symlinks (7.98.13); the page with all of them is docs/manual/LINK-RULES.md. Pure rules: it gets the places of the
 * tasks with each question, and `task-storage` keeps them.
 *
 *   hardlink/   where a task may be shown, as home or as hardlink
 */
object TaskLinksManifest : CapabilityManifest {
    override val capabilityId = "task-links"
    override val shortName = "link"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()
    override val serves: Set<Address> = setOf(
        Address("task-links", "hardlink", "hardlink.read"),   // a socket: where each task of a list is shown
        Address("task-links", "hardlink", "path.read"),   // a socket: the groups above many places
        Address("task-links", "hardlink", "shown.read"),   // a socket: which tasks are hidden with their groups
        Address("task-links", "hardlink", "hardlink.check"),   // a socket: may a task be in these groups
        Address("task-links", "hardlink", "home.select"),   // a socket: which tasks must go to the top list, because they are inside themselves
    )

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // No topics. Who asks a socket that does not answer gets "not known": then no task changes its group and no hardlink is made.
    }
}
