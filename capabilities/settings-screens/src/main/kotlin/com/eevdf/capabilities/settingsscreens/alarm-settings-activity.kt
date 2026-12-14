package com.eevdf.capabilities.settingsscreens

import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.StatusHandle
import com.eevdf.capabilities.settingsstorage.contract.ForegroundUserPrefs
import com.eevdf.capabilities.settingsstorage.contract.WakePrefs
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings → platform → alarm: two settings and one status row.
 *
 *   • Restore alarms after reboot (key `rearm_on_boot`, unchanged) — ON (default): after the phone restarts, the app is
 *     updated or its process starts again, the timer alarm and every scheduled / class wake still in the future are set
 *     again, and a timer or wake more than 2 minutes late gets a silent "missed" notice. OFF: nothing is restored or
 *     announced by itself; alarms are set again the next time the app is opened. This is the main switch of `boot-receiver`.
 *
 *   • Foreground user — OFF (default): nothing changes. ON: while this Android user is not the one in the foreground, an
 *     expired timer and a wake (scheduled or class) stay silent to a person, as in multi-device Handover; everything
 *     underneath goes on as before. Saved for this Android user only ([ForegroundUserPrefs]).
 *
 *   • Scheduler service (status only) — whether the app's accessibility service is on ("enabled" or "disabled"). It is not
 *     needed for restoring alarms (the boot broadcast does that), but on phones that block the boot broadcast (automatic
 *     start off) it is what starts the app after a restart, so the alarms are restored without the bubble feature being in
 *     use. Asked of the `accessibility` capability over the bus; the arrow opens Android's Accessibility settings.
 *
 * The rows and their explanations are in `assets/screens/alarm.screen.yaml`. Only the preferences live here ([WakePrefs],
 * [ForegroundUserPrefs]); `task-wake` and `alarm-ringer` read them. Nothing in this screen knows how a wake works.
 */
@AndroidEntryPoint
class AlarmSettingsActivity : ScreenActivity() {

    @Inject lateinit var bus: EventBus

    override val screenName = "alarm"

    private lateinit var serviceStatus: StatusHandle

    override fun onScreen(screen: ScreenHandle) {
        screen.toggle("rearm-on-boot").bind(
            get = { WakePrefs.isRearmOnBootEnabled(this) },
            set = { WakePrefs.setRearmOnBootEnabled(this, it) },
        )
        screen.toggle("foreground-user").bind(
            get = { ForegroundUserPrefs.isEnabled(this) },
            set = { ForegroundUserPrefs.setEnabled(this, it) },
        )
        serviceStatus = screen.status("scheduler-service")
        serviceStatus.onClick { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    override fun onResume() {
        super.onResume()
        refreshServiceStatus()   // the user may have just switched it on or off in Android's settings
    }

    /** Asks `accessibility` whether the service is on and shows the answer as the row's state. */
    private fun refreshServiceStatus() {
        lifecycleScope.launch {
            val on = bus.request(Topics.ACCESSIBILITY_STATUS_REQUESTED, Unit, "settings-screens") ?: false
            serviceStatus.state = if (on) "enabled" else "disabled"
        }
    }
}
