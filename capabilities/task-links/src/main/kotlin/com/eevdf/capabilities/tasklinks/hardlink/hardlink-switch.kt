package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter

/** The hardlink: one more real place of a task. */
internal val HARDLINK = KindDoor(Address("task-links", "hardlink", "hardlink.read"))

/** The switch of the `hardlink/` folder (7.98.13): the only way in. Only `place/` asks it (7.98.23). */
internal fun startHardlink(net: CoreRouter) { net.answerKind(HARDLINK, "hardlink-switch.kt", HardlinkPlaces) }
