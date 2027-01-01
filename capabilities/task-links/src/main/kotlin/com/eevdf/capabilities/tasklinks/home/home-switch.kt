package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter

/** The home: the group a task was made in or moved to. */
internal val HOME = KindDoor(Address("task-links", "home", "home.read"))

/** The switch of the `home/` folder (7.98.23): the only way in. Only `place/` asks it. */
internal fun startHome(net: CoreRouter) { net.answerKind(HOME, "home-switch.kt", HomePlaces) }
