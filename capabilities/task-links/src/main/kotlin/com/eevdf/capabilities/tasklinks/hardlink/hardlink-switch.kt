package com.eevdf.capabilities.tasklinks

import com.eevdf.kernel.network.CoreRouter

/** The switch of the `hardlink/` folder (7.98.13): the only way in. */
internal fun startHardlink(net: CoreRouter) {
    net.answer(HardlinkPlug.READ, "hardlink-switch.kt") { q -> HardlinkPlaces(true, Places.shown(q.homes, q.hardlinks)) }
    net.answer(HardlinkPlug.PATH, "hardlink-switch.kt") { q -> PathAnswer(true, Path.above(q.homes, q.hardlinks, q.starts)) }
    net.answer(HardlinkPlug.SHOWN, "hardlink-switch.kt") { q -> ShownAnswer(true, Shown.held(q.homes, q.hardlinks, q.away)) }
    net.answer(HardlinkPlug.CHECK, "hardlink-switch.kt") { q -> HardlinkAnswer(true, Allowed.refused(q.task, q.groups, q.places)) }
    net.answer(HardlinkPlug.SELECT, "hardlink-switch.kt") { q -> LoopAnswer(true, Loops.toTopList(q.homes)) }
}
