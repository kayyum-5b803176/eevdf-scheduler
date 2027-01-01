package com.eevdf.capabilities.logicgate

import com.eevdf.kernel.network.Port
import com.eevdf.kernel.network.SlotBoard

/** Asks everybody who is plugged in at [slot], again while somebody has something to add: a group that is hidden may hide what is in it. */
internal class OrGate(private val port: Port, private val board: SlotBoard, private val slot: String) {
    private val lines by lazy { board.plugs(slot).map { it.label to port.connect(GatePlug.input(it.call!!)) } }

    fun output(q: GateQuestion): GateOutput {
        val by = HashMap<String, MutableSet<String>>()
        while (true) {
            val before = by.size
            val on = HashMap<String, MutableSet<String>>()
            val missing = LinkedHashSet<String>()
            var until = Long.MAX_VALUE
            for ((name, line) in lines) {
                val reason = line.ask(GateQuestion(q.ids, q.items, q.rows, q.nowMs, by.keys.toSet()))
                if (!reason.known) missing += name
                for (id in reason.yes) by.getOrPut(id) { LinkedHashSet() } += name
                for ((tab, ids) in reason.yesOn) on.getOrPut(tab) { HashSet() } += ids
                until = minOf(until, reason.until)
            }
            if (by.size == before) return GateOutput(true, by, on, until, missing)
        }
    }
}
