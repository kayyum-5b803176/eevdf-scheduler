package com.eevdf.capabilities.logicgate

import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.SlotBoard

/** One line for each question of the app. */
class LogicGateStart(net: CoreRouter, board: SlotBoard) : CapabilityStart {
    private val port = net.port(Node("logic-gate", "gate-start.kt"))

    init { net.answer(HiddenPlug.READ, "gate-start.kt", OrGate(port, board, HiddenPlug.SLOT)::output) }
}
