package com.eevdf.capabilities.taskscheduling

import com.eevdf.kernel.network.CoreRouter

/** Makes the folders of this capability answer on the network (7.97.0). Built when the app starts, before anyone who asks them. */
class SchedulerStart(net: CoreRouter) {
    init { startFair(net); startQuota(net); startDeadline(net); startLoad(net); startRealtime(net); startSlots(net); startSleep(net); startShares(net) }
}
