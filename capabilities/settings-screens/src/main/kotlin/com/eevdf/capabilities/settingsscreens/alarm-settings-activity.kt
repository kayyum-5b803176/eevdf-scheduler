package com.eevdf.capabilities.settingsscreens

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.MenuItem
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.entities.SkeletonCardEntity
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.eevdf.capabilities.designsystem.entities.ToggleCardEntity
import com.eevdf.capabilities.designsystem.renderers.renderSkeletonCard
import com.eevdf.capabilities.designsystem.renderers.renderToggleCard
import com.eevdf.capabilities.settingsstorage.state.ForegroundUserPrefs
import com.eevdf.capabilities.settingsstorage.state.WakePrefs
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings → platform → alarm: two settings and one status line.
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
 *   • Scheduler service (status only) — whether the app's accessibility service is on. It is not needed for restoring alarms
 *     (the boot broadcast does that), but on phones that block the boot broadcast (automatic start off) it is what starts
 *     the app after a restart, so the alarms are restored without the bubble feature being in use. Asked of the
 *     `accessibility` capability over the bus; the button opens Android's Accessibility settings.
 *
 * Only the preferences live here ([WakePrefs], [ForegroundUserPrefs]); `task-wake` and `alarm-ringer` read them. Nothing in this screen
 * knows how a wake works.
 */
@AndroidEntryPoint
class AlarmSettingsActivity : AppCompatActivity() {

    @Inject lateinit var bus: EventBus

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_settings)

        val toolbar = findViewById<Toolbar>(R.id.alarmToolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Alarm"

        findViewById<FrameLayout>(R.id.rearmOnBootContainer).addView(
            renderToggleCard(
                this,
                ToggleCardEntity(
                    title = "Restore alarms after reboot",
                    description = "When on, after the phone restarts (once it is unlocked) or the app is updated, the running timer and every scheduled or class wake still to come are set again, so they fire on time as if nothing happened. One that came due more than 2 minutes ago is not rung: you get a silent \"missed\" notice, and it rings once when you open the app. When off, nothing is restored until you open the app.",
                    checked = WakePrefs.isRearmOnBootEnabled(this),
                    onCheckedChange = { isChecked -> WakePrefs.setRearmOnBootEnabled(this, isChecked) },
                ),
            )
        )

        // Skeleton card, toggle-shaped with info: the long explanation sits behind the title-row info icon.
        findViewById<FrameLayout>(R.id.foregroundUserContainer).addView(
            renderSkeletonCard(
                this,
                SkeletonCardEntity(
                    title = "Foreground user only",
                    subtitle = "Stays silent while another Android user is in front",
                    smallInputs = listOf(
                        SkeletonSmallInput.Toggle(
                            checked = ForegroundUserPrefs.isEnabled(this),
                            onChange = { isChecked -> ForegroundUserPrefs.setEnabled(this, isChecked) },
                        )
                    ),
                    info = "When on, a timer or wake that comes due while this Android user is in the background makes no sound or " +
                        "vibration and shows no banner or full-screen page, the same quiet way a phone that is not the one in use stays " +
                        "silent in Handover mode. The notification is still posted, without sound.\n\n" +
                        "Everything else keeps working as usual: the timer, wake and sync carry on, and the alarm stays active until it is " +
                        "stopped. It stays silent until you open the app; it does not start ringing later.\n\n" +
                        "If the user in front does not have this app, nobody is alerted until you switch back to this user.\n\n" +
                        "The setting is saved for this user only: turn it on in each user that should stay quiet. It only matters on a " +
                        "phone with more than one user.",
                ),
            )
        )
    }

    override fun onResume() {
        super.onResume()
        refreshServiceStatus()   // the user may have just switched it on or off in Android's settings
    }

    /** Asks `accessibility` whether the service is on and shows the answer on a card; the button opens Android's switch. */
    private fun refreshServiceStatus() {
        lifecycleScope.launch {
            val on = bus.request(Topics.ACCESSIBILITY_STATUS_REQUESTED, Unit, "settings-screens") ?: false
            val container = findViewById<FrameLayout>(R.id.schedulerServiceContainer)
            container.removeAllViews()
            container.addView(
                renderSkeletonCard(
                    this@AlarmSettingsActivity,
                    SkeletonCardEntity(
                        title = "Scheduler service",
                        subtitle = if (on) "On" else "Off: restore needs automatic start allowed for this app",
                        smallInputs = listOf(
                            SkeletonSmallInput.IconButton(SkeletonIcon.NAV_ARROW) {
                                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        ),
                        info = "The app's one Android accessibility service. Once it is on, Android starts it by itself every time " +
                            "the phone starts, which starts the app, so timers and wakes are restored even on phones that block " +
                            "automatic start. It is also what draws the call bubble.\n\n" +
                            "It does not read, store or send what is on your screen or anything you type, and it does not tap, " +
                            "swipe or press anything for you.\n\n" +
                            "Turn it on in Accessibility settings, under \"Scheduler service\". A phone that allows automatic start " +
                            "for this app does not need it for restoring alarms.",
                    ),
                )
            )
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
