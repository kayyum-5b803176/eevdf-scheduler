package com.eevdf.capabilities.settingsscreens

import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.settingsstorage.contract.QuickActionPrefs

/**
 * Control settings screen (`assets/screens/control.screen.yaml`; the Settings hub calls it "control").
 *
 *   • Quick Action — when enabled a second floating action button appears in MainActivity above the "Add Task" FAB. Tapping
 *     it selects the active interrupt task (INT-A or INT-B, whichever is currently shown) and then immediately starts the
 *     timer.
 *   • Hardware Keys — a row that opens [HardwareKeyActionActivity]; the screen file names it, so no code is needed here.
 */
class ButtonActionActivity : ScreenActivity() {

    override val screenName = "control"

    override fun onScreen(screen: ScreenHandle) {
        screen.toggle("quick-action").bind(
            get = { QuickActionPrefs.isQuickActionEnabled(this) },
            set = { on -> QuickActionPrefs.setQuickActionEnabled(this, on) },
        )
    }
}
