package com.eevdf.capabilities.settingsscreens

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.capabilities.navigationroutes.FileManagerRoute
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * Settings, the four-tab hub. What is on the screen is in `assets/screens/settings.screen.yaml`; this class only
 * says where the rows that leave this module go, and binds the one row whose target needs more than a screen name, and the power icon:
 * held, it shuts the whole app down (`shutdown.app.stop`, 7.88.0).
 */
@AndroidEntryPoint
class SettingsActivity : ScreenActivity() {

    @Inject lateinit var net: CoreRouter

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
        screen.action("power").onClick { shutDown() }
        screen.menuItem("commands").onClick { startActivity(AppRoutes.shutdownCommands(this)) }
    }

    private fun shutDown() {
        Toast.makeText(this, "Shutting down…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val reply = net.port(Node("settings-screens", "settings-activity.kt")).call<Fields, Fields>(APP_STOP, Fields.EMPTY)
            val problem = if (reply is Reply.Ok) reply.value.stringOr("error", "") else "The app could not be shut down ($reply)"
            if (problem.isNotEmpty()) Toast.makeText(this@SettingsActivity, problem, Toast.LENGTH_LONG).show()
        }
    }

    private companion object { val APP_STOP = Address("shutdown", "app.stop") }
}
