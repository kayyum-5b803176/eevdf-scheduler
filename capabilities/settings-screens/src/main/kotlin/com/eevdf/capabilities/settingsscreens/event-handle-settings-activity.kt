package com.eevdf.capabilities.settingsscreens

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.eevdf.capabilities.designsystem.entities.SkeletonCardEntity
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.eevdf.capabilities.designsystem.output.SkeletonCardView
import com.eevdf.capabilities.designsystem.renderers.renderSkeletonCard
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.eventbus.UserLinkStatus
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings → App → event handle service: how the Android users of one phone share the events of the app.
 *
 *   Cross-user cards   One switch for THIS Android user. On: an alarm ringing in another user also shows here as a card
 *                      with a Stop button, and only ONE user of the phone makes the sound.
 *   Who rings          Read-only explanation of the order (foreground user, then the one that ran the timer last).
 *
 * The page knows nothing about how the link works: it publishes [Topics.USER_LINK_ENABLE_REQUESTED] and reads the retained
 * [Topics.USER_LINK_STATUS_CHANGED], like any other screen talking to a capability over the bus.
 */
@AndroidEntryPoint
class EventHandleSettingsActivity : AppCompatActivity() {

    @Inject lateinit var bus: EventBus

    private lateinit var container: LinearLayout
    private lateinit var linkCard: SkeletonCardView
    private lateinit var problemText: TextView
    private var shownOn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_event_handle_settings)

        val toolbar = findViewById<Toolbar>(R.id.eventHandleToolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Event handle service"

        container = findViewById(R.id.eventHandleCards)
        val status = bus.getLast(Topics.USER_LINK_STATUS_CHANGED) ?: UserLinkStatus()
        shownOn = status.enabled

        linkCard = renderSkeletonCard(this, linkEntity(status))
        container.addView(linkCard)

        problemText = TextView(this).apply {
            setTextIsSelectable(true)
            textSize = 13f
            val pad = (8 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE
        }
        container.addView(problemText)

        container.addView(renderSkeletonCard(this, SkeletonCardEntity(
            title = "Who rings",
            subtitle = "One user of the phone makes the sound",
            metric = "Foreground user, then last-run user",
            info = "When a timer, a class wake or a scheduled wake comes due, every Android user of the phone that has " +
                "Cross-user cards on hears about it. Only one of them rings; the others show the same alarm as a card " +
                "with a Stop button and stay silent.\n\n" +
                "Order: the user in the foreground first, so you hear it and can stop it. If that user cannot ring (its " +
                "app is not running, or the switch is off), the user that ran the timer last, then the next one, " +
                "after a 3 second wait each. A user that is not asked in time rings anyway, so an alarm is never lost.\n\n" +
                "Other phones are not affected: every phone that is linked over Bluetooth still rings, each with one " +
                "user.\n\n" +
                "Switch it on in every user that should take part. A user that has it off rings as before.",
        )))

        bindStatus(status)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // The adb permission may have been granted while this page was away, so look again once a second.
                while (true) {
                    bindStatus(bus.getLast(Topics.USER_LINK_STATUS_CHANGED) ?: UserLinkStatus())
                    delay(1_000L)
                }
            }
        }
    }

    private fun metric(s: UserLinkStatus) = when {
        !s.enabled -> "Off"
        s.problem != null -> "On — needs attention"
        s.users.isEmpty() -> "On — no other user seen yet"
        else -> "On — seen: " + s.users.joinToString(", ")
    }

    private fun linkEntity(s: UserLinkStatus) = SkeletonCardEntity(
        title = "Cross-user cards",
        subtitle = "Show an alarm ringing in another user here, with a Stop button",
        metric = metric(s),
        smallInputs = listOf(switchInput(s.enabled)),
        info = "When a timer's alarm rings in one Android user, the other users that have this switched on see the " +
            "same alarm card with a Stop button. Stop there stops the alarm where it rings.\n\n" +
            "It also makes only one user of the phone ring (see Who rings).\n\n" +
            "Switch it on in every user that should take part. It uses the phone's global settings, so each of those " +
            "users needs the one-time adb permission shown below when it is missing, and a notification stays up " +
            "while it is on so Android keeps the app running when you switch users.",
    )

    private fun switchInput(on: Boolean) = SkeletonSmallInput.Toggle(checked = on) { want ->
        shownOn = want
        lifecycleScope.launch { bus.publish(Topics.USER_LINK_ENABLE_REQUESTED, want, "settings-screens") }
        // The controller answers with a new status a moment later; the one-second look picks it up.
    }

    private fun bindStatus(s: UserLinkStatus) {
        linkCard.metric = metric(s)
        if (shownOn != s.enabled) {
            shownOn = s.enabled
            linkCard.smallInputs = listOf(switchInput(s.enabled))
        }
        problemText.visibility = if (s.problem != null) View.VISIBLE else View.GONE
        problemText.text = s.problem.orEmpty()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
