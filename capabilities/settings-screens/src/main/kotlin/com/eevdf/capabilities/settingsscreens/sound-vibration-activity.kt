package com.eevdf.capabilities.settingsscreens

import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.settingsstorage.contract.VibrationPrefs

/**
 * Sound & vibration settings screen (`assets/screens/sound-vibration.screen.yaml`).
 *
 *   • Profile Settings — a row that opens [ProfileSettingsActivity]; the screen file names it, so no code is needed here.
 *   • Haptic Feedback on Buttons — a short vibration on every UI button tap.
 */
class SoundVibrationActivity : ScreenActivity() {

    private val prefs by lazy { getSharedPreferences("eevdf_prefs", MODE_PRIVATE) }

    override val screenName = "sound-vibration"

    override fun onScreen(screen: ScreenHandle) {
        screen.toggle("haptic").bind(
            get = { prefs.getBoolean(VibrationPrefs.KEY_HAPTIC, VibrationPrefs.DEFAULT_HAPTIC) },
            set = { on -> prefs.edit().putBoolean(VibrationPrefs.KEY_HAPTIC, on).apply() },
        )
    }
}
