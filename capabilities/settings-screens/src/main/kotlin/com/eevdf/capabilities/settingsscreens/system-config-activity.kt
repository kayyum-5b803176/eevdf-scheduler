package com.eevdf.capabilities.settingsscreens

import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.output.OptionSheet
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.settingsstorage.contract.Hoist
import com.eevdf.capabilities.settingsstorage.contract.HoistDirection
import com.eevdf.capabilities.settingsstorage.contract.HoistPrefs
import com.eevdf.capabilities.settingsstorage.contract.OverQuota
import com.eevdf.capabilities.settingsstorage.contract.OverQuotaPrefs

/**
 * Settings → core → system config.
 *
 *   • hoist level — how far an active deadline / realtime task hoists its parent groups on the Schedule tab: down or up, and the
 *     level icon for 0 to 7. What they mean: [Hoist].
 *   • over quota — whether a task over its quota goes to the end of its list ([OverQuota]).
 *
 * The screen is `assets/screens/system-config.screen.yaml`; its options there must be the labels of [HoistDirection] and [OverQuota]. Only the
 * preference lives here ([HoistPrefs]); `task-list-screen` reads it and re-orders the Schedule tab when it changes.
 */
class SystemConfigActivity : ScreenActivity() {

    override val screenName = "system-config"

    override fun onScreen(screen: ScreenHandle) {
        val card = screen.choice("hoist-level")
        card.bind(
            get = { HoistPrefs.get(this).direction.label },
            set = { label -> HoistPrefs.set(this, HoistPrefs.get(this).copy(direction = HoistDirection.fromLabel(label))) },
        )
        fun showLevel() { card.note = "level ${HoistPrefs.get(this).level}" }
        showLevel()
        card.onExtra(SkeletonIcon.LAYERS) {
            OptionSheet.show(this, Hoist.LEVELS.map { "$it" }, "${HoistPrefs.get(this).level}", { picked ->
                HoistPrefs.set(this, HoistPrefs.get(this).copy(level = picked.toInt()))
                showLevel()
            })
        }
        screen.choice("over-quota").bind(
            get = { OverQuotaPrefs.get(this).label },
            set = { label -> OverQuotaPrefs.set(this, OverQuota.fromLabel(label)) },
        )
    }
}
