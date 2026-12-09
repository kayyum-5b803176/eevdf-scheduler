package com.eevdf.capabilities.taskwake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The preempt alert over the lock screen: the screen a full-screen intent opens when a wake comes due with the
 * app closed and the device locked or off — what the expired-timer screen is for the timer. It shows the same
 * card text the timer card does and has ONE button, Dismiss (through [WakeCoordinator]): preempting is answered
 * on the card, in the app. A class END alert (deadline budget spent / realtime window closed) also has Pause. It closes by itself when the wake is answered anywhere else (the notification's
 * Dismiss, the card in the app).
 */
@AndroidEntryPoint
class WakeAlertActivity : AppCompatActivity() {

    @Inject lateinit var coordinator: WakeCoordinator

    private var receiverRegistered = false

    private val ended = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val data = coordinator.alertData() ?: run { finish(); return }
        setContentView(buildView(data))

        ContextCompat.registerReceiver(this, ended, IntentFilter(ACTION_ALERT_ENDED), ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    override fun onDestroy() {
        if (receiverRegistered) unregisterReceiver(ended)
        super.onDestroy()
    }

    private fun buildView(data: WakeCoordinator.AlertData): LinearLayout {
        val pad = dp(24)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#8E1B1B"))
            setPadding(pad, pad, pad, pad)

            addView(TextView(context).apply {
                text = data.title
                setTextColor(Color.WHITE)
                textSize = 26f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = data.subtitle
                setTextColor(Color.parseColor("#E6FFFFFF"))
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(32))
            })
            addView(Button(context).apply {
                text = "Dismiss"
                setOnClickListener {
                    coordinator.answerShownAsync(accepted = false)
                    finish()
                }
            })
            // A class END alert (budget spent / window closed) is answered with Pause as well.
            data.pauseLabel?.let { label ->
                addView(Button(context).apply {
                    text = label
                    setOnClickListener {
                        coordinator.answerShownAsync(accepted = true)
                        finish()
                    }
                })
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_TASK_ID = "wake_task_id"

        /** Sent (package-scoped) when the alert ends, so an open alert screen closes itself. */
        const val ACTION_ALERT_ENDED = "com.eevdf.scheduler.ACTION_WAKE_ALERT_ENDED"
    }
}
