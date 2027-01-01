package com.eevdf.capabilities.logicgate

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** What a feature needs to give a reason, and what an asker gets. Nothing here belongs to one app; the questions of this app have a file each ([HiddenPlug]). */
object GatePlug {
    /** The end of a feature that gives a reason at [address]. */
    fun input(address: Address) = Socket<GateQuestion, GateInput>(address, ifBroken = GateInput(false, emptySet()))
}

/** One place of a thing: it is in [parent], null = at the top. [link]: what put it there, null = its home. [holds]: others can be in it. */
class Item(val id: String, val parent: String?, val link: String?, val holds: Boolean)

/** [rows]: the things as the asker has them; who knows that type may look at them. [said]: the yes of all reasons given so far. */
class GateQuestion(val ids: List<String>, val items: List<Item>, val rows: List<Any>, val nowMs: Long, val said: Set<String> = emptySet()) {
    override fun toString() = "${ids.size} things"
}

/** What one feature says. [yes]: everywhere. [yesOn]: only on that tab. [until]: when this can change by the clock alone, epoch ms. */
class GateInput(val known: Boolean, val yes: Set<String>, val yesOn: Map<String, Set<String>> = emptyMap(), val until: Long = Long.MAX_VALUE) {
    override fun toString() = if (known) "yes for ${yes.size}" else "unknown"
}

/**
 * The answer: one yes is enough. [by]: each thing with a yes, and who said it. [on]: the same for one tab. [until]: look again then.
 * [missing]: who did not answer. Then it is good enough to show, but nothing that follows from it may be stored.
 */
class GateOutput(val known: Boolean, val by: Map<String, Set<String>>, val on: Map<String, Set<String>> = emptyMap(), val until: Long = Long.MAX_VALUE, val missing: Set<String> = emptySet()) {
    override fun toString() = if (!known) "unknown" else "yes for ${by.size}" + if (missing.isEmpty()) "" else ", no answer from ${missing.joinToString()}"
}
