package com.eevdf.capabilities.settingsscreens

import android.content.res.Configuration
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.ToggleHandle
import com.eevdf.capabilities.settingsstorage.state.DisplayPrefs

/**
 * Display settings (`assets/screens/display.screen.yaml`): tab "ui" (dark mode, simple mode, SI unit format, window calibrate)
 * and tab "render" (rows into the layout and color screens, which are not screen files).
 *
 * Window Calibrate is one card: its switch turns the feature on, its hamburger opens the profile sheet. The sheet lists the live
 * window (size, multi-window, picture-in-picture) above FLOAT / NORMAL / MINI, each with a record button (save the current window
 * size into it) and a clear button. The card's line shows the window and the profile it matches; it is refreshed whenever the
 * screen is resumed or the window is resized, and the open sheet is redrawn with it.
 */
class DisplaySettingsActivity : ScreenActivity() {

    override val screenName = "display"

    private var calibrate: ToggleHandle? = null
    private var sheet: OptionSheet.ActionSheetHandle? = null

    override fun onScreen(screen: ScreenHandle) {
        screen.choice("dark-mode").bind(
            get = {
                when (DisplayPrefs.getDarkMode(this)) { "light" -> "Light"; "dark" -> "Dark"; else -> "System" }
            },
            set = { label ->
                DisplayPrefs.setDarkMode(this, label.lowercase())
                DisplayPrefs.applyDarkMode(this)
            },
        )
        screen.toggle("simple-mode").bind(
            get = { DisplayPrefs.isSimpleModeEnabled(this) },
            set = { DisplayPrefs.setSimpleModeEnabled(this, it) },
        )
        screen.toggle("unit-format").bind(
            get = { DisplayPrefs.isUnitFormatEnabled(this) },
            set = { DisplayPrefs.setUnitFormatEnabled(this, it) },
        )
        calibrate = screen.toggle("window-calibrate").also { card ->
            card.bind(
                get = { DisplayPrefs.isAutoAdjustEnabled(this) },
                set = { DisplayPrefs.setAutoAdjustEnabled(this, it) },
            )
            card.onMenu { openProfiles() }
        }
        refreshWindow()
    }

    override fun onResume() {
        super.onResume()
        refreshWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshWindow()
    }

    // ── Window calibrate ──────────────────────────────────────────────────────

    private fun windowWidth() = resources.configuration.screenWidthDp
    private fun windowHeight() = resources.configuration.screenHeightDp

    /** Rewrites the card's line and redraws the sheet if it is open. */
    private fun refreshWindow() {
        val matched = DisplayPrefs.matchProfile(this, windowWidth(), windowHeight())
        calibrate?.detail = "${windowWidth()} × ${windowHeight()}" + (matched?.let { " · ${it.name}" } ?: "")
        sheet?.refresh()
    }

    private fun openProfiles() {
        sheet = OptionSheet.showActions(
            context = this,
            info = {
                listOf(
                    "Window" to "${windowWidth()} × ${windowHeight()} dp",
                    "Multi-window" to isInMultiWindowMode.toString(),
                    "Picture-in-picture" to isInPictureInPictureMode.toString(),
                )
            },
            rows = {
                val matched = DisplayPrefs.matchProfile(this, windowWidth(), windowHeight())
                DisplayPrefs.CalibrateProfile.values().map { profile ->
                    val w = DisplayPrefs.getCalibrateW(this, profile)
                    val h = DisplayPrefs.getCalibrateH(this, profile)
                    val isSet = w != DisplayPrefs.CALIBRATE_NOT_SET
                    OptionSheet.ActionRow(
                        name = profile.name,
                        detail = if (isSet) "$w × $h" else "not set",
                        marked = matched == profile,
                        canRecord = !(isSet && w == windowWidth() && h == windowHeight()),
                        canClear = isSet,
                        onRecord = {
                            DisplayPrefs.setCalibrate(this, profile, windowWidth(), windowHeight())
                            refreshCard()
                        },
                        onClear = {
                            DisplayPrefs.clearCalibrate(this, profile)
                            refreshCard()
                        },
                    )
                }
            },
            onDismiss = { sheet = null },
        )
    }

    /** The card's line only; the sheet redraws itself after its own buttons. */
    private fun refreshCard() {
        val matched = DisplayPrefs.matchProfile(this, windowWidth(), windowHeight())
        calibrate?.detail = "${windowWidth()} × ${windowHeight()}" + (matched?.let { " · ${it.name}" } ?: "")
    }
}
