package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter

/** The symlink: an arrow to a task. */
internal val SYMLINK = KindDoor(Address("task-links", "symlink", "symlink.read"))

/** The switch of the `symlink/` folder (7.98.23): the only way in. Only `place/` asks it. */
internal fun startSymlink(net: CoreRouter) { net.answerKind(SYMLINK, "symlink-switch.kt", SymlinkPlaces) }
