package com.eevdf.capabilities.multidevicesync

/**
 * The switch of the `settings/` folder (7.79.6). It hears `settings/settings.changed` from `settings-storage` and asks it for values and
 * to use them: `switchCalls["settings"]` in the manifest. A trace that stops here names this file.
 */
internal object SettingsSwitch {
    /** The folder's name, which is also the switch's name in addresses and in the manifest. */
    const val FOLDER = "settings"
}
