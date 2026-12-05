package com.eevdf.capabilities.multidevicesync

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.eevdf.capabilities.designsystem.entities.SkeletonCardEntity
import com.eevdf.capabilities.designsystem.entities.SkeletonFullInput
import com.eevdf.capabilities.designsystem.entities.SkeletonSmallInput
import com.eevdf.capabilities.designsystem.output.SkeletonCardView
import com.eevdf.capabilities.designsystem.renderers.renderSkeletonCard
import com.eevdf.capabilities.multidevicesync.logic.PingEntry
import com.eevdf.capabilities.multidevicesync.logic.PingLogState
import com.eevdf.capabilities.multidevicesync.logic.PingSenderState
import com.eevdf.capabilities.multidevicesync.logic.PingUi
import com.eevdf.capabilities.multidevicesync.logic.SyncCoordinator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The "Tool" tab of the Multiuser screen: the multiuser ping.
 *
 * Built from the design-system skeleton card (title / subtitle / metric / input), as the rest of the settings pages
 * are. This class only draws what [SyncCoordinator.ping] publishes and passes taps back; it holds no ping state.
 *
 *   Ping card       title, subtitle, live status line, interval dropdown, Start/Stop switch, info sheet
 *   Sender cards    one per other user: running / stopped, last ping number and how long ago
 *   Ping log        newest first, with the delay and whether the receiving app was open or in the background
 *
 * Phase 1: pinging goes on while the user switches to another Android user (the loop belongs to the sync
 * coordinator), but another user's pings are read only while its app is on screen, and the Tool tab asks the
 * coordinator for a faster look at the folder while it is visible ([SyncCoordinator.setFastPoll]).
 */
internal class PingToolTab(
    private val activity: AppCompatActivity,
    private val coordinator: SyncCoordinator,
) {
    private val hint: TextView = activity.findViewById(R.id.tvToolHint)
    private val cards: LinearLayout = activity.findViewById(R.id.toolCards)
    private val senderCards: LinearLayout = activity.findViewById(R.id.pingSenderCards)
    private val logText: TextView = activity.findViewById(R.id.tvPingLog)

    private var intervalSec = DEFAULT_INTERVAL
    private lateinit var pingCard: SkeletonCardView
    /** What the Start/Stop switch currently shows, so it is rebuilt only when the real state differs. */
    private var shownRunning = false
    private var lastUi = PingUi()
    private var lastLog = PingLogState()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    init {
        pingCard = renderSkeletonCard(activity, pingEntity(running = false, metric = "Stopped"))
        cards.addView(pingCard)

        activity.findViewById<View>(R.id.btnClearPingLog).setOnClickListener { coordinator.ping.clearLog() }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { coordinator.ping.ui.collect { bindPing(it) } }
                launch { coordinator.ping.logState.collect { bindLog(it) } }
                // "1.2 s ago" must keep moving while nothing new arrives.
                launch {
                    while (true) {
                        delay(1_000L)
                        bindLog(lastLog)
                    }
                }
            }
        }
    }

    /** Called with every sync state: the tab is usable only while sync is on. */
    fun bindSync(syncOn: Boolean) {
        hint.visibility = if (syncOn) View.GONE else View.VISIBLE
        cards.visibility = if (syncOn) View.VISIBLE else View.GONE
    }

    // ── Ping card ─────────────────────────────────────────────────────────────

    private fun pingEntity(running: Boolean, metric: String) = SkeletonCardEntity(
        title = "Ping other users",
        subtitle = "Sends a small message to the shared folder",
        metric = metric,
        fullInput = SkeletonFullInput.Dropdown(
            options = INTERVALS.map { it.first },
            selected = INTERVALS.firstOrNull { it.second == intervalSec }?.first,
            onSelect = { label -> INTERVALS.firstOrNull { it.first == label }?.let { intervalSec = it.second } },
        ),
        smallInputs = listOf(startStopSwitch(running)),
        info = "A ping is a small message written to the shared sync folder every few seconds. Other users of this " +
            "phone list it in their Ping log when their app next reads the folder, so you can see whether a message " +
            "gets from one user to another, and how fast.\n\n" +
            "The log shows, for each ping, whether the receiving app was open or in the background. Between two " +
            "different phones the delay is not shown, because their clocks can differ.\n\n" +
            "Pinging stops by itself after 10 minutes, when sync is switched off, or when the folder cannot be written.",
    )

    private fun startStopSwitch(running: Boolean) = SkeletonSmallInput.Toggle(checked = running) { on ->
        shownRunning = on
        if (on) coordinator.ping.start(intervalSec) else coordinator.ping.stop()
        // If starting was refused the state does not change; make sure the switch shows the truth.
        pingCard.post { bindPing(coordinator.ping.ui.value) }
    }

    private fun bindPing(ui: PingUi) {
        lastUi = ui
        pingCard.metric = when {
            ui.running && ui.seq == 0L -> "Starting…"
            ui.running -> "Sending #${ui.seq} · every ${ui.intervalSec} s"
            else -> ui.note ?: "Stopped"
        }
        if (shownRunning != ui.running) {
            shownRunning = ui.running
            // Rebuilds only the switch row; the dropdown keeps the chosen interval.
            pingCard.smallInputs = listOf(startStopSwitch(ui.running))
        }
    }

    // ── Log ───────────────────────────────────────────────────────────────────

    private fun bindLog(state: PingLogState) {
        lastLog = state

        senderCards.removeAllViews()
        val now = System.currentTimeMillis()
        for (s in state.senders) senderCards.addView(senderCard(s, now))

        logText.text = if (state.entries.isEmpty()) {
            "No pings received yet. Start a ping in another user."
        } else {
            state.entries.take(MAX_SHOWN).joinToString("\n\n") { describe(it) }
        }
    }

    private fun senderCard(s: PingSenderState, now: Long) = renderSkeletonCard(
        activity,
        SkeletonCardEntity(
            title = s.name,
            subtitle = if (s.running) "Running" else "Stopped",
            metric = "Last ping  #${s.seq} · ${ago(now - s.sentAt)}",
        ),
    )

    private fun describe(e: PingEntry): String {
        val at = timeFormat.format(Date(e.atMs))
        return when (e.kind) {
            PingEntry.Kind.RECEIVED -> {
                val sent = timeFormat.format(Date(e.sentAt))
                val delay = if (e.delayMs >= 0L) " · +${duration(e.delayMs)}" else " · other phone"
                "$at  #${e.seq} from ${e.senderName}\n" +
                    "          sent $sent$delay\n" +
                    "          receiver: ${e.receiverState}"
            }
            PingEntry.Kind.MISSED -> {
                val range = if (e.seqTo > e.seq) "#${e.seq}–#${e.seqTo}" else "#${e.seq}"
                "$at  missed $range from ${e.senderName}"
            }
            PingEntry.Kind.STOPPED ->
                "$at  ${e.senderName} stopped after #${e.seq}\n" +
                    "          receiver: ${e.receiverState}"
        }
    }

    private fun duration(ms: Long): String = when {
        ms < 60_000L -> "%.1f s".format(Locale.US, ms / 1000.0)
        ms < 3_600_000L -> "${ms / 60_000L} min"
        else -> "${ms / 3_600_000L} h"
    }

    private fun ago(ms: Long): String = when {
        ms < 1_000L -> "just now"
        ms < 60_000L -> "${ms / 1000L} s ago"
        ms < 3_600_000L -> "${ms / 60_000L} min ago"
        else -> "${ms / 3_600_000L} h ago"
    }

    private companion object {
        const val DEFAULT_INTERVAL = 5
        const val MAX_SHOWN = 60
        val INTERVALS = listOf("2 seconds" to 2, "5 seconds" to 5, "10 seconds" to 10)
    }
}
