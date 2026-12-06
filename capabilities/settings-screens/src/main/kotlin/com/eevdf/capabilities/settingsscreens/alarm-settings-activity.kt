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
 *   • Re-arm wakes after reboot — ON (default): after the phone restarts, every wake that is
 *     still in the future is put back into AlarmManager. OFF: nothing is re-armed at boot;
 *     wakes are re-armed the next time the app is opened. A wake whose time passed while the
 *     phone was off is reported as "missed" either way — this switch never silences that.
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
                    title = "Re-arm wakes after reboot",
                    description = "When on, a task's scheduled wake that is still in the future is set again after the phone restarts, so it still fires on time. When off, wakes are set again the next time you open the app. A wake that came due while the phone was off is always reported as missed.",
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
