package com.eevdf.capabilities.multidevicesync

/**
 * The switch of the `alarm/` folder (7.79.6). `alarm-ringer` asks here whether a timer may ring (`alarm/ring.check`) and `task-wake`
 * whether a wake may (`alarm/wake.check`); both are critical. What the folder may send is `switchCalls["alarm"]` in the manifest. A
 * trace that stops here names this file. The answers are in `alarm-sync.kt`, which the coordinator also starts and tells what it saw.
 */
internal object AlarmSwitch {
    /** The folder's name, which is also the switch's name in addresses and in the manifest. */
    const val FOLDER = "alarm"
}
