package com.eevdf.capabilities.settingsscreens

import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.settingsstorage.contract.HardwareKeyPrefs

/**
 * Settings → control → hardware keys (`assets/screens/hardware-keys.screen.yaml`).
 *
 * One card per assignable key (Volume Up / Volume Down / Power). Each shows the key's bound action and opens the actions
 * in an option sheet. An action already bound to a DIFFERENT key is shown greyed with "(used by <key>)" and cannot be
 * picked, so one action is never on two keys ([HardwareKeyPrefs.setAction] also clears it elsewhere as a safety net).
 * The Power key offers only None / Stop ([HardwareKeyPrefs.selectableActionsFor]).
 *
 * Reached from the "Hardware Keys" row on [ButtonActionActivity]. This screen replaces the old key list plus the
 * per-key option page.
 */
class HardwareKeyActionActivity : ScreenActivity() {

    override val screenName = "hardware-keys"

    override fun onScreen(screen: ScreenHandle) {
        bindKey(screen, "volume-up", HardwareKeyPrefs.KEY_VOLUME_UP)
        bindKey(screen, "volume-down", HardwareKeyPrefs.KEY_VOLUME_DOWN)
        bindKey(screen, "power", HardwareKeyPrefs.KEY_POWER)
    }

    private fun bindKey(screen: ScreenHandle, id: String, key: String) {
        val actions = HardwareKeyPrefs.selectableActionsFor(key)
        fun actionOf(label: String) = actions.first { HardwareKeyPrefs.actionLabel(it) == label }

        val card = screen.choice(id)
        card.options = actions.map { HardwareKeyPrefs.actionLabel(it) }
        card.disabled = {
            actions.mapNotNull { action ->
                HardwareKeyPrefs.keyBoundTo(this, action, exceptKey = key)
                    ?.let { owner -> HardwareKeyPrefs.actionLabel(action) to "used by ${HardwareKeyPrefs.keyLabel(owner)}" }
            }.toMap()
        }
        card.bind(
            get = { HardwareKeyPrefs.actionLabel(HardwareKeyPrefs.getAction(this, key)) },
            set = { label -> HardwareKeyPrefs.setAction(this, key, actionOf(label)) },
        )
    }
}
