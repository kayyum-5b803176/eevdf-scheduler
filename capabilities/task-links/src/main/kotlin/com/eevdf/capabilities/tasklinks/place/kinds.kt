package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.Port

/** Every type of place. The home is first. */
internal val KINDS = listOf(HOME, HARDLINK, SYMLINK)

/** All places of all types, or null when one type does not answer: then nobody may say "these are all". */
internal class Kinds(port: Port, kinds: List<KindDoor>) {
    private val lines = kinds.map { port.connect(it.socket) }

    fun places(tree: PlaceTree): List<Place>? {
        val out = ArrayList<Place>(tree.homes.size + tree.links.size)
        for (line in lines) out += line.ask(tree).also { if (!it.known) return null }.places
        return out
    }
}
