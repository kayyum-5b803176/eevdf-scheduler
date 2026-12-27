package com.eevdf.capabilities.multidevicesync

/**
 * The switch `logic` of this capability (7.39.0). Its folder is gone since 7.79.1; the name stays in the addresses until the folders
 * (`engine/`, `folder/`, `link/`, `settings/`, `alarm/`) get switches of their own. The files know only this switch: a packet one of them sends
 * leaves the folder through it, goes up to the capability's `manifest.kt` (the router) and from there to the core; a packet for an
 * endpoint in this folder, such as `multi-device-sync/logic/ring.check`, comes in through it. What the folder may send is
 * `switchCalls["logic"]` in the manifest. A trace that stops here names this file.
 *
 * The capability's other files sit in its top folder, which has no switch: they leave straight through the router.
 */
internal object LogicSwitch {
    /** The folder's name, which is also the switch's name in addresses and in the manifest. */
    const val FOLDER = "logic"
}
