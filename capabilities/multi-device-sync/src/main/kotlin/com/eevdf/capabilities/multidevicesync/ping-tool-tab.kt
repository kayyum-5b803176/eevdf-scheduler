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
import com.eevdf.capabilities.multidevicesync.logic.GlobalPingCodec
import com.eevdf.capabilities.multidevicesync.logic.PingEntry
import com.eevdf.capabilities.multidevicesync.logic.PingLogState
import com.eevdf.capabilities.multidevicesync.logic.PingSenderState
import com.eevdf.capabilities.multidevicesync.logic.PingTransport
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
    private lateinit var linkCard: SkeletonCardView
    private var shownLinkOn = false
    private var lastLink = com.eevdf.kernel.eventbus.UserLinkStatus()
    private lateinit var transportCard: SkeletonCardView
    private lateinit var listenCard: SkeletonCardView
    private lateinit var setupText: TextView
    private lateinit var linkProblem: TextView
    private var shownTransport = PingTransport.SYNC
    private var shownListening = false
    /** What the Start/Stop switch currently shows, so it is rebuilt only when the real state differs. */
    private var shownRunning = false
    private var lastUi = PingUi()
    private var lastLog = PingLogState()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    init {
        linkCard = renderSkeletonCard(activity, linkEntity(lastLink))
        cards.addView(linkCard)

        pingCard = renderSkeletonCard(activity, pingEntity(running = false, metric = "Stopped"))
        cards.addView(pingCard)

        transportCard = renderSkeletonCard(activity, transportEntity(PingTransport.SYNC))
        cards.addView(transportCard)
        listenCard = renderSkeletonCard(activity, listenEntity(listening = false, metric = "Off"))
        cards.addView(listenCard)
        linkProblem = TextView(activity).apply {
            setTextIsSelectable(true)
            textSize = 13f
            val pad = (8 * activity.resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE
        }
        cards.addView(linkProblem, 1)
        setupText = TextView(activity).apply {
            setTextIsSelectable(true)
            textSize = 13f
            val pad = (8 * activity.resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE
        }
        cards.addView(setupText)

        activity.findViewById<View>(R.id.btnClearPingLog).setOnClickListener { coordinator.ping.clearLog() }

        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { coordinator.ping.ui.collect { bindPing(it) } }
                launch { coordinator.ping.logState.collect { bindLog(it) } }
                launch { coordinator.userLink.collect { bindLink(it) } }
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
        // The tab is usable without sync: the global-setting transport does not need it.
        hint.text = "Sync folder mode needs Multiuser Sync switched on. Global setting mode works without it."
        hint.visibility = if (syncOn) View.GONE else View.VISIBLE
        cards.visibility = View.VISIBLE
    }

    /** The adb permission may have been granted while the screen was away. */
    fun onResume() = coordinator.ping.refreshSetup()

    // ── Ping card ─────────────────────────────────────────────────────────────

    private fun pingEntity(running: Boolean, metric: String) = SkeletonCardEntity(
        title = "Ping other users",
        subtitle = "Sends a small message to the other users",
        metric = metric,
        fullInput = SkeletonFullInput.Dropdown(
            options = INTERVALS.map { it.first },
            selected = INTERVALS.firstOrNull { it.second == intervalSec }?.first,
            onSelect = { label -> INTERVALS.firstOrNull { it.first == label }?.let { intervalSec = it.second } },
        ),
        smallInputs = listOf(startStopSwitch(running)),
        info = "A ping is a small message sent every few seconds. Other users of this phone list it in their Ping " +
            "log, so you can see whether a message gets from one user to another, and how fast.\n\n" +
            "The log shows, for each ping, whether the receiving app was open or in the background, and which " +
            "transport carried it. Between two different phones (sync folder only) the delay is not shown, " +
            "because their clocks can differ.\n\n" +
            "Pinging stops by itself after 10 minutes, or after 5 failed writes in a row.",
    )

    // ── Cross-user cards ──────────────────────────────────────────────────────

    private fun linkMetric(s: com.eevdf.kernel.eventbus.UserLinkStatus) = when {
        !s.enabled -> "Off"
        s.problem != null -> "On — needs attention"
        s.users.isEmpty() -> "On — no other user seen yet"
        else -> "On — seen: " + s.users.joinToString(", ")
    }

    private fun linkEntity(s: com.eevdf.kernel.eventbus.UserLinkStatus) = SkeletonCardEntity(
        title = "Cross-user cards",
        subtitle = "Show an alarm ringing in another user here, with a Stop button",
        metric = linkMetric(s),
        smallInputs = listOf(linkSwitch(s.enabled)),
        info = "When a timer's alarm rings in one Android user, the other users that have this switched on see the " +
            "same alarm card with a Stop button. Stop there stops the alarm where it rings.\n\n" +
            "Switch it on in every user that should take part. It uses the phone's global settings, so each of those " +
            "users needs the one-time adb permission shown below, and a notification stays up while it is on so " +
            "Android keeps the app running when you switch users.\n\n" +
            "The card appears in the app's main screen of the other user; the alarm itself rings, and stops, only " +
            "in the user that owns it.",
    )

    private fun linkSwitch(on: Boolean) = SkeletonSmallInput.Toggle(checked = on) { want ->
        shownLinkOn = want
        coordinator.setUserLink(want)
        linkCard.post { bindLink(coordinator.userLink.value) }
    }

    private fun bindLink(s: com.eevdf.kernel.eventbus.UserLinkStatus) {
        lastLink = s
        linkCard.metric = linkMetric(s)
        if (shownLinkOn != s.enabled) {
            shownLinkOn = s.enabled
            linkCard.smallInputs = listOf(linkSwitch(s.enabled))
        }
        linkProblem.visibility = if (s.problem != null) View.VISIBLE else View.GONE
        linkProblem.text = s.problem.orEmpty()
    }

    // ── Transport and listening cards ─────────────────────────────────────────

    private fun transportLabel(t: PingTransport) = if (t == PingTransport.GLOBAL) GLOBAL_LABEL else SYNC_LABEL

    private fun transportDropdown(selected: PingTransport) = SkeletonFullInput.Dropdown(
        options = listOf(SYNC_LABEL, GLOBAL_LABEL),
        selected = transportLabel(selected),
        onSelect = { label ->
            shownTransport = if (label == GLOBAL_LABEL) PingTransport.GLOBAL else PingTransport.SYNC
            coordinator.ping.setTransport(shownTransport)
            // Refused while a ping runs: put the dropdown back to what is really selected.
            transportCard.post { bindPing(coordinator.ping.ui.value) }
        },
    )

    private fun transportEntity(t: PingTransport) = SkeletonCardEntity(
        title = "Transport",
        subtitle = "How the ping travels between users",
        metric = transportLabel(t),
        fullInput = transportDropdown(t),
        info = "Sync folder: the ping is written to the shared sync folder (the SD card) and read when the other " +
            "user's app syncs. A user that is switched away usually cannot reach that card.\n\n" +
            "Global setting: the ping is written to the phone's global settings, which every user can read, so " +
            "it needs neither the card nor Multiuser Sync. Sending needs a one-time permission per Android user, " +
            "granted with adb (the command is shown on this tab). Receiving needs no permission. " +
            "Choose before you press Start; it cannot be changed while a ping is running.",
    )

    private fun listenEntity(listening: Boolean, metric: String) = SkeletonCardEntity(
        title = "Listen in background",
        subtitle = "Keep watching for global-setting pings while this user is switched away",
        metric = metric,
        smallInputs = listOf(listenSwitch(listening)),
        info = "While this tab is on screen, global-setting pings from other users are watched automatically. " +
            "Turn this on to keep watching after you switch to another user; a notification shows while it is on. " +
            "It switches itself off after 30 minutes. The log then says \"app in background\" for pings that " +
            "arrived while this user was switched away.",
    )

    private fun listenSwitch(on: Boolean) = SkeletonSmallInput.Toggle(checked = on) { want ->
        shownListening = want
        coordinator.ping.setBackgroundListen(want)
        listenCard.post { bindPing(coordinator.ping.ui.value) }
    }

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
        transportCard.metric = transportLabel(ui.transport)
        if (shownTransport != ui.transport) {
            shownTransport = ui.transport
            transportCard.fullInput = transportDropdown(ui.transport)
        }
        listenCard.metric = when {
            ui.listening -> "Listening"
            else -> ui.listenNote ?: "Off"
        }
        if (shownListening != ui.listening) {
            shownListening = ui.listening
            listenCard.smallInputs = listOf(listenSwitch(ui.listening))
        }
        if (ui.transport == PingTransport.GLOBAL) {
            setupText.visibility = View.VISIBLE
            setupText.text = ui.globalProblem
                ?: "Ready: this user may send. Every user that should send needs the same permission, granted for its own user number."
        } else {
            setupText.visibility = View.GONE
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
                    "          receiver: ${e.receiverState} · ${via(e)}"
            }
            PingEntry.Kind.MISSED -> {
                val range = if (e.seqTo > e.seq) "#${e.seq}–#${e.seqTo}" else "#${e.seq}"
                "$at  missed $range from ${e.senderName}"
            }
            PingEntry.Kind.STOPPED ->
                "$at  ${e.senderName} stopped after #${e.seq}\n" +
                    "          receiver: ${e.receiverState} · ${via(e)}"
        }
    }

    private fun via(e: PingEntry) = if (GlobalPingCodec.isGlobalMember(e.member)) "via global setting" else "via sync folder"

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
        const val SYNC_LABEL = "Sync folder"
        const val GLOBAL_LABEL = "Global setting"
        val INTERVALS = listOf("2 seconds" to 2, "5 seconds" to 5, "10 seconds" to 10)
    }
}
