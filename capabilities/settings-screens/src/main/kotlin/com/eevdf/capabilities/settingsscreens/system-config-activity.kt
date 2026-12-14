package com.eevdf.capabilities.settingsscreens

import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.settingsstorage.contract.HoistLevel
import com.eevdf.capabilities.settingsstorage.contract.HoistPrefs

/**
 * Settings → core → system config.
 *
 *   • hoist level — how far a deadline / realtime hoist climbs on the Schedule tab.
 *       sibling: the task only moves to the top of its own group (a group keeps the place its OWN class earns).
 *       root   : every ancestor of an active DL/RT task is hoisted at its own level too, up to the top (default).
 *
 * The screen is `assets/screens/system-config.screen.yaml`; its options there must be the [HoistLevel] labels. Only the
 * preference lives here ([HoistPrefs]); `task-list-screen` reads it and re-orders the Schedule tab when it changes.
 */
class SystemConfigActivity : ScreenActivity() {

    override val screenName = "system-config"

    override fun onScreen(screen: ScreenHandle) {
        screen.choice("hoist-level").bind(
            get = { HoistPrefs.getLevel(this).label },
            set = { label -> HoistPrefs.setLevel(this, HoistLevel.fromLabel(label)) },
        )
    }
}
