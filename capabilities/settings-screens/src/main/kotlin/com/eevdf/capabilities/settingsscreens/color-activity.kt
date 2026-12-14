package com.eevdf.capabilities.settingsscreens

import android.content.res.Configuration
import android.widget.Toast
import com.eevdf.capabilities.designsystem.output.ColorSheet
import com.eevdf.capabilities.designsystem.output.PaletteColors
import com.eevdf.capabilities.designsystem.output.ThemeColors
import com.eevdf.capabilities.designsystem.output.ThemeMode
import com.eevdf.capabilities.designsystem.output.ThemeRole
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle

/**
 * Display > Render > Color. The page is `assets/screens/color.screen.yaml`: tab "UI" holds one colour card for each [ThemeRole]
 * (the toolbar, the accent, the page, the timer card), tab "Palette" holds the colour matrix the colours are picked from.
 *
 * A pick in the sheet is only staged here; Apply saves every staged pick (light and dark) and builds the screen again in the new
 * colours, Reset all clears every role back to the look's own. Only palette swatches can be picked, never a free colour.
 * The Palette tab is [ColorPaletteTab]: the colour matrix, moved over unchanged.
 */
class ColorActivity : ScreenActivity() {

    override val screenName = "color"

    /** The swatch token staged for each role, in light and in dark mode; null is the look's own colour. */
    private val light = HashMap<ThemeRole, String?>()
    private val dark = HashMap<ThemeRole, String?>()

    private lateinit var screen: ScreenHandle

    private val night: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen
        for (role in ThemeRole.values()) {
            light[role] = ThemeColors.token(this, role, false)
            dark[role] = ThemeColors.token(this, role, true)
        }
        for (role in ThemeRole.values()) {
            screen.color(role.id).onClick {
                ColorSheet.show(this, role, { isNight -> staged(role, isNight) }) { mode, token ->
                    if (mode != ThemeMode.DARK) light[role] = token
                    if (mode != ThemeMode.LIGHT) dark[role] = token
                    show(role)
                }
            }
            show(role)
        }
        screen.button("reset").onClick {
            ThemeColors.clearAll(this)
            Toast.makeText(this, "Colors reset", Toast.LENGTH_SHORT).show()
            recreate()
        }
        screen.button("apply").onClick {
            for (role in ThemeRole.values()) {
                ThemeColors.save(this, role, ThemeMode.LIGHT, light[role])
                ThemeColors.save(this, role, ThemeMode.DARK, dark[role])
            }
            Toast.makeText(this, "Colors applied", Toast.LENGTH_SHORT).show()
            recreate()
        }
        ColorPaletteTab.show(this, screen.slot("palette").container)
    }

    private fun staged(role: ThemeRole, isNight: Boolean): String? = if (isNight) dark[role] else light[role]

    /** The card of [role]: the colour now staged for the mode on show, named, and drawn on the button. */
    private fun show(role: ThemeRole) {
        val token = staged(role, night)
        val card = screen.color(role.id)
        card.state = PaletteColors.swatch(token)?.label ?: "Look's own"
        card.show(PaletteColors.color(this, token) ?: ThemeColors.own(this, role))
    }
}
