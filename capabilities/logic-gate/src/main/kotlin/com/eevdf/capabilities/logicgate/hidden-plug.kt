package com.eevdf.capabilities.logicgate

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Socket

/** The question of this app: which tasks are hidden? Another app that takes this folder puts its own question here. */
object HiddenPlug {
    val READ = Socket<GateQuestion, GateOutput>(Address("logic-gate", "hidden.read"), ifBroken = GateOutput(false, emptyMap()))

    /** A feature that hides tasks plugs in here. In its manifest: `Plug("gate.hidden", "My feature", call = its address)`. */
    const val SLOT = "gate.hidden"
}
