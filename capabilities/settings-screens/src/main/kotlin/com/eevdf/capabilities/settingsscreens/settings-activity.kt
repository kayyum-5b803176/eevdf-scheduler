package com.eevdf.capabilities.settingsscreens

import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.capabilities.navigationroutes.FileManagerRoute

/**
 * Settings, the four-tab hub. What is on the screen is in `assets/screens/settings.screen.yaml`; this class only
 * says where the rows that leave this module go, and binds the one row whose target needs more than a screen name.
 */
class SettingsActivity : ScreenActivity() {

    override val screenName = "settings"

    override val routes = mapOf(
        "auto-switch" to AppRoutes.AUTO_SWITCH,
        "backup" to AppRoutes.BACKUP,
        "sync" to AppRoutes.SYNC,
    )

    override fun onScreen(screen: ScreenHandle) {
        screen.nav("files").onClick {
            startActivity(
                FileManagerRoute.intent(this, FileManagerRoute.ACTION_FILES, FileManagerRoute.MODE_BROWSE, title = "Files")
            )
        }
    }
}
