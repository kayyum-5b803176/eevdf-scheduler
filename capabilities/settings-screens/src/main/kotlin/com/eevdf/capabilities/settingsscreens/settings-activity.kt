package com.eevdf.capabilities.settingsscreens

import android.content.Intent
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.Node as ScreenNode
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenDef
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.ToolbarEntry
import com.eevdf.capabilities.navigationroutes.AppRoutes
import com.eevdf.capabilities.navigationroutes.FileManagerRoute
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Plug
import com.eevdf.kernel.network.Reply
import com.eevdf.kernel.network.SlotBoard
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * The settings hub. The tabs and rows are `assets/screens/settings.screen.yaml` (page: PageGray, by the engine); this
 * says where the rows that leave this module go, and binds the one row whose target needs more than a screen name.
 *
 * What other capabilities plugged into its slots (7.90.0) is added without knowing any of them: buttons in the toolbar, held for three
 * seconds (`settings.toolbar`), entries of the overflow menu (`settings.menu`) and rows at the end of the tab `app` (`settings.page`).
 */
@AndroidEntryPoint
class SettingsActivity : ScreenActivity() {

    @Inject lateinit var net: CoreRouter
    @Inject lateinit var slots: SlotBoard

    override val screenName = "settings"

    override val routes = mapOf(
        "auto-switch" to AppRoutes.AUTO_SWITCH,
        "backup" to AppRoutes.BACKUP,
        "sync" to AppRoutes.SYNC,
    )

    override fun plugged(def: ScreenDef): ScreenDef = def.plus(
        toolbar = slots.plugs(TOOLBAR).mapIndexed { i, p -> ToolbarEntry("action", "$TOOLBAR-$i", p.label, kind = "hold", iconRes = p.icon) } +
            slots.plugs(MENU).mapIndexed { i, p -> ToolbarEntry("item", "$MENU-$i", p.label) },
        tab = "app",
        rows = slots.plugs(PAGE).mapIndexed { i, p -> ScreenNode("nav", mapOf("id" to "$PAGE-$i", "label" to p.label, "subtitle" to p.detail), emptyMap(), emptyList()) },
    )

    override fun onScreen(screen: ScreenHandle) {
        screen.nav("files").onClick {
            startActivity(
                FileManagerRoute.intent(this, FileManagerRoute.ACTION_FILES, FileManagerRoute.MODE_BROWSE, title = "Files")
            )
        }
        slots.plugs(TOOLBAR).forEachIndexed { i, plug -> screen.action("$TOOLBAR-$i").onClick { run(plug) } }
        slots.plugs(MENU).forEachIndexed { i, plug -> screen.menuItem("$MENU-$i").onClick { run(plug) } }
        slots.plugs(PAGE).forEachIndexed { i, plug -> screen.nav("$PAGE-$i").onClick { run(plug) } }
    }

    private fun run(plug: Plug) {
        plug.opens?.let { startActivity(Intent().setClassName(packageName, it)); return }
        val command = plug.call ?: return
        if (plug.detail.isNotEmpty() && plug.slot != PAGE) Toast.makeText(this, plug.detail, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val reply = net.port(Node("settings-screens", "settings-activity.kt")).call<Fields, Fields>(command, Fields.EMPTY)
            val problem = if (reply is Reply.Ok) reply.value.stringOr("error", "") else "It did not work ($reply)"
            if (problem.isNotEmpty()) Toast.makeText(this@SettingsActivity, problem, Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        const val TOOLBAR = "settings.toolbar"
        const val MENU = "settings.menu"
        const val PAGE = "settings.page"
    }
}
