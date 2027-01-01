package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.CoreRouter

/** Makes the folders of this capability answer on the network. Made at process start. */
class LinksStart(net: CoreRouter) : CapabilityStart {
    init {
        startHome(net)
        startHardlink(net)
        startSymlink(net)
        startPlace(net)
    }
}
