package com.eevdf.capabilities.settingsscreens

import android.content.res.Configuration
import com.eevdf.capabilities.designsystem.entities.CardTheme
import com.eevdf.capabilities.designsystem.entities.EditVariant
import com.eevdf.capabilities.designsystem.entities.MaterialVersion
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.output.ColorPresets
import com.eevdf.capabilities.designsystem.output.PresetSheet
import com.eevdf.capabilities.designsystem.output.CardThemePrefs
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.ToggleHandle
import com.eevdf.capabilities.settingsstorage.contract.DisplayPrefs
import com.eevdf.capabilities.settingsstorage.contract.CalibrateProfile

/**
 * Display settings (`assets/screens/display.screen.yaml`): tab "ui" (dark mode, simple mode, SI unit format, window calibrate),
 * tab "theme" (the theme picker and a preview in the chosen theme) and tab "render" (rows into the layout and color screens,
 * which are not screen files).
 *
 * Picking a theme saves it and recreates the screen, which comes back on the theme tab (the tab is carried in the intent), so
 * the cards and the preview are drawn in the new theme at once.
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
        val themeCard = screen.choice("theme")
        themeCard.bind(
            get = { CardThemePrefs.get(this).label },
            set = { label ->
                CardThemePrefs.set(this, CardTheme.fromLabel(label))
                intent.putExtra(EXTRA_TAB, THEME_TAB)
                window.decorView.post { recreate() }
            },
        )
        // The layers icon beside the hamburger: only the Material theme has versions (Material 1, 2 and 3).
        themeCard.onExtra(SkeletonIcon.LAYERS) {
            OptionSheet.show(this, MaterialVersion.labels, CardThemePrefs.materialVersion(this).label, { label ->
                CardThemePrefs.setMaterialVersion(this, MaterialVersion.fromLabel(label))
                intent.putExtra(EXTRA_TAB, THEME_TAB)
                window.decorView.post { recreate() }
            })
        }
        val onMaterial = CardThemePrefs.get(this) == CardTheme.MATERIAL
        themeCard.extraVisible = onMaterial
        themeCard.note = if (onMaterial) "version " + CardThemePrefs.materialVersion(this).id else null
        // The colour presets: the palette icon opens the sheet; a tap applies a preset at once and the screen is built again when it closes.
        val presetCard = screen.status("color-preset")
        var presetChanged = false
        presetCard.state = ColorPresets.activeLabel(this)
        presetCard.onClick(SkeletonIcon.PALETTE) {
            PresetSheet.show(this,
                onApplied = { presetChanged = true; presetCard.state = ColorPresets.activeLabel(this) },
                onClosed = {
                    if (presetChanged) {
                        intent.putExtra(EXTRA_TAB, THEME_TAB)
                        window.decorView.post { recreate() }
                    }
                })
        }
        screen.choice("variant").bind(
            get = { CardThemePrefs.variant(this).label },
            set = { label -> CardThemePrefs.setVariant(this, EditVariant.fromLabel(label)) },   // read when the editor opens
        )
        showPreview(screen)
        val tab = intent.getIntExtra(EXTRA_TAB, 0)
        if (tab > 0) screen.tabs.select(tab)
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

    /** Sample values for the preview cards; nothing in it is saved. */
    private fun showPreview(screen: ScreenHandle) {
        screen.menu("preview-task").also {
            it.entry.set("Backup nightly")
            it.metric = "Backup nightly · no parent"
        }
        screen.duration("preview-slice").seconds = 5400
        screen.duration("preview-quota-time").seconds = 3600
        screen.number("preview-share").value = 40
        screen.toggle("preview-realtime").checked = true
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
                CalibrateProfile.values().map { profile ->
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

    private companion object {
        const val EXTRA_TAB = "display_tab"
        const val THEME_TAB = 1
    }
}
