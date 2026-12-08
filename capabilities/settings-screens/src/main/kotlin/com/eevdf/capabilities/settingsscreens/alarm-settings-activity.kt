package com.eevdf.capabilities.settingsscreens

import android.os.Bundle
import android.view.MenuItem
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.eevdf.capabilities.designsystem.entities.SkeletonCardEntity
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.eevdf.capabilities.designsystem.entities.ToggleCardEntity
import com.eevdf.capabilities.designsystem.renderers.renderSkeletonCard
import com.eevdf.capabilities.designsystem.renderers.renderToggleCard
import com.eevdf.capabilities.settingsstorage.state.ForegroundUserPrefs
import com.eevdf.capabilities.settingsstorage.state.WakePrefs

/**
 * Settings → platform → alarm: two settings.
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
 * Only the preferences live here ([WakePrefs], [ForegroundUserPrefs]); `task-wake` and `alarm-ringer` read them. Nothing in this screen
 * knows how a wake works.
 */
class AlarmSettingsActivity : AppCompatActivity() {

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

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
