package com.eevdf.capabilities.userlink

import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.contracts.RingingAlarm
import com.eevdf.kernel.eventbus.CardAction
import com.eevdf.kernel.eventbus.CardButton
import com.eevdf.kernel.eventbus.CardKind
import com.eevdf.kernel.eventbus.CardPriority
import com.eevdf.kernel.eventbus.CardSpec
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationAction
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.eventbus.UserLinkRing
import com.eevdf.kernel.eventbus.WakeHandOff
import com.eevdf.kernel.eventbus.UserLinkStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Remembers whether cross-user cards are on for this Android user. A preference on a phone; a field in tests. */
internal interface LinkPrefs {
    var enabled: Boolean
}

/**
 * Cross-user cards: the expired-alarm card of one Android user, shown to the other users of the phone, with a Stop
 * that stops the alarm where it rings.
 *
 *   owner user                         global settings                  viewer user
 *   ALARM_RINGING ─▶ my snapshot ─────▶ eevdf_link_u<me>  ─────▶ remote card ─▶ CARD_SHOW "remote:u<me>:alarm"
 *   ALARM_STOP_REQUESTED ◀─ command ◀── eevdf_link_u<viewer> ◀── CARD_ACTION "stop" on that card
 *
 *  • The owner's side is driven by the process-wide alarm topics, NOT by the card on its screen: the card exists only
 *    while that user's main screen is open, a ringing alarm does not need one.
 *  • Stopping goes through [Topics.ALARM_STOP_REQUESTED], which `alarm-ringer` answers without any screen; the stop is
 *    then carried to other phones by the existing sync exactly as a local Stop would be.
 *  • The viewer's card is an ordinary card: `timer-card` draws it and knows nothing about this capability.
 *  • While on, the capability holds a foreground-service claim (SPECIAL_USE, no time limit) so the process survives
 *    its user being switched away; it is off by default.
 *  • A user that keeps owning a card re-writes its snapshot every [HEARTBEAT_MS], so a viewer can tell a killed
 *    process from a long ring: a snapshot not refreshed for [LinkEngine.STALE_MS] is treated as gone.
 */
class UserLinkController internal constructor(
    private val bus: EventBus,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val store: LinkStore,
    private val myUserId: Int,
    userName: () -> String,
    private val prefs: LinkPrefs,
    private val ringingNow: () -> RingingAlarm? = { null },
    private val pollMs: Long = POLL_MS,
    private val heartbeatMs: Long = HEARTBEAT_MS,
    /** A live check: is THIS Android user the one in the foreground right now? */
    private val foreground: () -> Boolean = { false },
    /** How long each lower-ranked user waits for the ones ahead of it to say they ring. */
    private val stepMs: Long = UserLinkRing.STEP_MS,
    /** A wake rung here for another user is not ended just because its card has not reached my side yet. */
    private val ringGraceMs: Long = RING_GRACE_MS,
) {
    private val engine = LinkEngine(store, myUserId, userName) { clock.nowEpochMillis() }
    private val lock = Any()

    private class Ringing(val title: String, val sinceMs: Long)

    @Volatile private var ringing: Ringing? = null
    @Volatile private var problem: String? = null
    @Volatile private var lastRunAt = 0L
    private var users: List<String> = emptyList()
    private var lastStatus: UserLinkStatus? = null
    private var watchJob: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Remote cards on screen now, by card id → what they showed (to replace or remove them). */
    private val shown = HashMap<String, CardSpec>()
    /** The cards my own screens and capabilities show right now (never the remote ones this capability puts up). */
    private val localShown = LinkedHashMap<String, CardSpec>()
    private val sharePending = java.util.concurrent.atomic.AtomicBoolean(false)

    /** A wake I am ringing for another user: stops when its card goes, when a button is pressed, or from the notification. */
    private class ActiveRing(val holder: Int, val cardId: String, val taskName: String, val startedAt: Long)
    @Volatile private var activeRing: ActiveRing? = null
    /** When Stop was pressed on a card. The card stays closed meanwhile; if the owner still rings after a while, it comes back. */
    private val pressedAt = HashMap<String, Long>()

    init {
        bus.subscribe(Topics.ALARM_RINGING, CAPABILITY_ID) { event ->
            if (!event.silent) {
                ringing = Ringing(event.taskName, clock.nowEpochMillis())
                refreshOwn()
            }
        }
        bus.subscribe(Topics.ALARM_STOPPED, CAPABILITY_ID) {
            ringing = null
            engine.setClaim(null)
            refreshOwn()
        }
        // "Who ran the timer last": a start pressed or triggered here (a bubble tap, a call switch), or a start seen while
        // this user is the one on screen. A start that merely arrives by sync into a background user does not count.
        bus.subscribe(Topics.TIMER_START_REQUESTED, CAPABILITY_ID) { touchRun() }
        bus.subscribe(Topics.ALARM_TIMER_START_REQUESTED, CAPABILITY_ID) { if (foreground()) touchRun() }
        bus.respondTo(Topics.USER_LINK_MAY_RING_REQUESTED, CAPABILITY_ID) { taskName -> mayRing(taskName) }
        bus.subscribe(Topics.CARD_ACTION, CAPABILITY_ID) { action -> onCardAction(action) }
        // Every card my own side shows is shared, so the other users can show it and press its buttons.
        bus.subscribe(Topics.CARD_SHOW, CAPABILITY_ID) { spec ->
            if (!spec.id.startsWith(REMOTE_PREFIX)) {
                val changed = synchronized(localShown) { localShown.put(spec.id, spec) != spec }
                if (changed && spec.kind != CardKind.ALARM) scheduleShare()
            }
        }
        bus.subscribe(Topics.CARD_HIDE, CAPABILITY_ID) { id ->
            if (!id.startsWith(REMOTE_PREFIX)) {
                val removed = synchronized(localShown) { localShown.remove(id) }
                if (removed != null && removed.kind != CardKind.ALARM) scheduleShare()
            }
        }
        bus.respondTo(Topics.USER_LINK_HAND_OFF_REQUESTED, CAPABILITY_ID) { req -> handOff(req) }
        bus.subscribe(Topics.USER_LINK_ENABLE_REQUESTED, CAPABILITY_ID) { on -> setEnabled(on) }
        bus.subscribe(Topics.APP_FOREGROUND_CHANGED, CAPABILITY_ID) { foreground ->
            // The app on screen is allowed to start the service; a process the system started in the background may not be.
            if (foreground && prefs.enabled) claimService(true)
            if (prefs.enabled) refreshPresence()
        }
        bus.subscribe(Topics.FOREGROUND_SERVICE_REFUSED, CAPABILITY_ID) { owner ->
            if (owner == SERVICE_OWNER) {
                problem = "Android would not keep the app running in the background. Open the app and switch Cross-user cards off and on."
                publishStatus()
            }
        }
        current = this
        // A process that starts with the switch left on resumes watching at once; otherwise just report "off".
        scope.launch { if (prefs.enabled) activate() else publishStatus() }
    }

    // ── Switching on and off ──────────────────────────────────────────────────

    private suspend fun setEnabled(on: Boolean) {
        prefs.enabled = on
        if (on) activate() else deactivate()
    }

    private suspend fun activate() {
        // An alarm that is already ringing when the switch goes on is shared at once.
        if (ringing == null) {
            ringingNow()?.let { ringing = Ringing(it.taskName, it.firedEpoch.takeIf { t -> t > 0L } ?: clock.nowEpochMillis()) }
        }
        engine.resume()
        problem = store.writeProblem()
        engine.setPresence(foreground(), lastRunAt)
        claimService(true)
        synchronized(lock) {
            if (watchJob?.isActive != true) watchJob = scope.launch { watchLoop() }
        }
        refreshOwn()
        publishStatus()
    }

    private suspend fun deactivate() {
        synchronized(lock) { watchJob?.cancel(); watchJob = null }
        claimService(false)
        // Take my own cards back and clear what I put up for the others, then leave the registry so nobody waits for me.
        engine.setCards(emptyList())
        engine.setClaim(null)
        if (store.writeProblem() == null) { engine.publish(); engine.unregister() }
        for (id in shown.keys.toList()) bus.publish(Topics.CARD_HIDE, id, CAPABILITY_ID)
        shown.clear()
        pressedAt.clear()
        engine.setShared(emptyList())
        endRing()
        problem = null
        users = emptyList()
        publishStatus()
    }

    // ── Owner side: tell the others what I am ringing ─────────────────────────

    private suspend fun refreshOwn() {
        if (!prefs.enabled) return
        val r = ringing
        engine.setCards(if (r == null) emptyList() else listOf(LinkCard("ALARM", r.title, r.sinceMs)))
        engine.setShared(sharedNow())
        val ok = engine.publish()
        problem = if (ok) null else (store.writeProblem() ?: engine.lastError)
        publishStatus()
    }

    // ── One user rings ────────────────────────────────────────────────────────

    /** The Android user changed foreground (the platform's switch broadcast, or the app coming or going from the screen). */
    fun notifyPresenceChanged() {
        scope.launch { if (prefs.enabled) refreshPresence() }
    }

    private suspend fun touchRun() {
        lastRunAt = clock.nowEpochMillis()
        if (prefs.enabled) refreshPresence()
    }

    private suspend fun refreshPresence() {
        if (engine.setPresence(foreground(), lastRunAt)) refreshOwn()
    }

    /**
     * The answer to "may THIS user make the sound?" Rings at once when this is the foreground user; otherwise waits for the
     * users ranked ahead to claim the alarm and rings itself when none did, after one step per rank. Whoever rings writes
     * "I am ringing" first, which is what silences the others. Any trouble reading or writing means yes: a second ring
     * beats a missed one.
     */
    private suspend fun mayRing(taskName: String): Boolean {
        if (!prefs.enabled) return true
        return try {
            val me = RingCandidate(myUserId, foreground(), lastRunAt)
            val ahead = engine.readOthers().map { RingCandidate(it.userId, it.foreground, it.lastRunAt) }
            val waitMs = RingRanking.waitSteps(me, ahead) * stepMs
            var waited = 0L
            while (true) {
                if (claimedByAnother(taskName)) return false
                if (waited >= waitMs) break
                val d = minOf(CLAIM_POLL_MS, waitMs - waited)
                delay(d)
                waited += d
            }
            val mine = LinkClaim(taskName, clock.nowEpochMillis())
            engine.setClaim(mine)
            if (!engine.publish()) { engine.setClaim(null); return true }      // cannot tell the others: ring anyway
            // Two users that claimed at the same moment can each miss the other's write. Give both writes a moment to land,
            // then every user looks at the same set of claims and agrees on one winner: the earliest claim, then the
            // lowest user id. Alone on the phone there is nobody to wait for.
            if (engine.hasOtherUsers()) {
                delay(CLAIM_SETTLE_MS)
                val beaten = claimsOfOthers(taskName).any { (user, c) -> c.at < mine.at || (c.at == mine.at && user < myUserId) }
                if (beaten) {
                    engine.setClaim(null)
                    engine.publish()
                    return false
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            true
        }
    }

    private fun claimsOfOthers(taskName: String): List<Pair<Int, LinkClaim>> {
        val t = clock.nowEpochMillis()
        return engine.readOthers().mapNotNull { s ->
            val c = s.claim ?: return@mapNotNull null
            if (c.taskName == taskName && t - c.at <= CLAIM_FRESH_MS && engine.isLive(s)) s.userId to c else null
        }
    }

    private fun claimedByAnother(taskName: String) = claimsOfOthers(taskName).isNotEmpty()

    // ── Viewer side: watch the others ─────────────────────────────────────────

    private suspend fun watchLoop() {
        val stopObserving = store.observe { wake.trySend(Unit) }
        try {
            while (true) {
                try {
                    pollOnce()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problem = "Cross-user cards: ${e.javaClass.simpleName}: ${(e.message ?: "").take(100)}"
                    publishStatus()
                }
                withTimeoutOrNull(pollMs) { wake.receive() }
            }
        } finally {
            stopObserving()
        }
    }

    internal suspend fun pollOnce() {
        engine.ensureRegistered()   // a registration lost to a simultaneous write comes back here
        val others = engine.readOthers()
        val result = engine.absorb(others)

        // 1. Commands addressed to me: stop what I am ringing, press a card's button, ring for another user's wake.
        var changed = result.outboxChanged
        for ((from, cmd) in result.incoming) {
            when (cmd.action) {
                ACTION_STOP_ALARM -> if (ringing != null) bus.publish(Topics.ALARM_STOP_REQUESTED, Unit, CAPABILITY_ID)
                ACTION_CARD -> replayCardAction(cmd.arg)
                ACTION_RING -> { if (onRing(from, cmd, others)) changed = true }
            }
            engine.markApplied(cmd.id)
            changed = true
        }

        // 2. Cards the others own → ordinary cards on my screen.
        val desired = LinkedHashMap<String, CardSpec>()
        for (s in others) {
            if (!engine.isLive(s)) continue
            for (c in s.cards) if (c.kind == "ALARM") desired[cardId(s.userId)] = alarmCard(cardId(s.userId), s, c)
        }
        val local = synchronized(localShown) { localShown.values.toList() }
        // The same card held by two users (a synced timer) is shown once; so is one I already have myself.
        val taken = HashSet<Pair<CardKind, String>>(local.filter { it.kind != CardKind.ALARM }.map { it.kind to it.title })
        for (s in others.sortedBy { it.userId }) {
            if (!engine.isLive(s)) continue
            for (c in s.shared) {
                if (!taken.add(c.kind to c.title)) continue
                val id = genericId(s.userId, c.id)
                desired[id] = c.copy(
                    id = id,
                    subtitle = if (c.subtitle.isBlank()) "in ${s.name}" else "${c.subtitle} · in ${s.name}",
                )
            }
        }
        val t = clock.nowEpochMillis()
        pressedAt.keys.retainAll(desired.keys)
        for ((id, spec) in desired) {
            val p = pressedAt[id]
            if (p != null && t - p > RESHOW_MS) { pressedAt.remove(id); shown.remove(id) } // still there: the press did not arrive
            if (shown[id] != spec) {
                shown[id] = spec
                bus.publish(Topics.CARD_SHOW, spec, CAPABILITY_ID)
            }
        }
        for (id in shown.keys.toList()) {
            if (id !in desired) { shown.remove(id); bus.publish(Topics.CARD_HIDE, id, CAPABILITY_ID) }
        }

        // A wake I am ringing for another user ends when its card is gone (answered there, or its user died).
        activeRing?.let { r ->
            if (genericId(r.holder, r.cardId) !in desired && t - r.startedAt > ringGraceMs) endRing()
        }

        // A claim whose alarm never reported ringing or stopping does not stay up for ever.
        engine.currentClaim?.let { if (t - it.at > CLAIM_KEEP_MS && activeRing == null) { engine.setClaim(null); changed = true } }

        // 3. Keep my own value fresh while it says something, and when something about it changed.
        val due = engine.hasLiveContent() && clock.nowEpochMillis() - engine.lastPublishAt >= heartbeatMs
        if (changed || due) refreshOwn()

        val names = others.map { it.name }.sorted()
        if (names != users) { users = names; publishStatus() }
    }

    // ── Sharing my cards, and pressing the others' ────────────────────────────

    private fun sharedNow(): List<CardSpec> =
        synchronized(localShown) { localShown.values.filter { it.kind != CardKind.ALARM }.sortedBy { it.id } }

    /** Cards change in bursts (a timer ticking state, a wake alert): write once after things settle. */
    private fun scheduleShare() {
        if (!prefs.enabled || !sharePending.compareAndSet(false, true)) return
        scope.launch {
            delay(SHARE_DEBOUNCE_MS)
            sharePending.set(false)
            if (prefs.enabled && engine.setShared(sharedNow())) refreshOwn()
        }
    }

    /** A button pressed in another user on a card of mine: answer it as if it were pressed here. */
    private suspend fun replayCardAction(arg: String) {
        val p = arg.split(ARG_SEP)
        if (p.size != 3) return
        val known = synchronized(localShown) { p[0] in localShown }
        if (!known) return                                  // the card is gone: nothing to press
        bus.publish(Topics.CARD_ACTION, CardAction(p[0], p[1], p[2] == "1"), CAPABILITY_ID)
    }

    // ── A wake of another user rings here ─────────────────────────────────────

    /**
     * The answer to "hand this wake's ring to the user the person is using". True: another user took it, stay silent here.
     * A wake lives in one Android user only, so nobody else hears it and nobody would claim it on their own: this user asks
     * the one in the foreground, and rings itself when that user does not take it within a step.
     */
    private suspend fun handOff(req: WakeHandOff): Boolean {
        if (!prefs.enabled) return false
        return try {
            if (foreground()) {                                // the person is in this user: it rings here
                engine.setClaim(LinkClaim(req.taskName, clock.nowEpochMillis()))
                engine.publish()
                return false
            }
            if (claimsOfOthers(req.taskName).isNotEmpty()) return true
            val target = RingRanking.order(
                engine.readOthers().filter { it.foreground }.map { RingCandidate(it.userId, true, it.lastRunAt) },
            ).firstOrNull() ?: return false                      // nobody is known to be in front: ring here
            engine.setShared(sharedNow())                        // my wake card is in my value before they look
            val cmd = engine.send(target.userId, ACTION_RING, packRing(req))
            if (!engine.publish()) { engine.withdraw(cmd.id); return false }
            var waited = 0L
            while (waited < stepMs) {
                if (claimsOfOthers(req.taskName).isNotEmpty()) return true
                delay(CLAIM_POLL_MS)
                waited += CLAIM_POLL_MS
            }
            engine.withdraw(cmd.id)                              // too late: it must not ring after I did
            engine.publish()
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** Rings for another user's wake when this is the user the person is in. True when my value changed. */
    private suspend fun onRing(from: Int, cmd: LinkCommand, others: List<LinkSnapshot>): Boolean {
        val p = cmd.arg.split(ARG_SEP)
        if (p.size != 5) return false
        val (task, title, text, profile, cardId) = p
        val now = clock.nowEpochMillis()
        if (now - cmd.at > stepMs + RING_FRESH_SLACK_MS) return false              // the sender already rang itself
        if (!foreground()) return false                                            // not in front: say nothing, it will ring there
        val already = activeRing
        if (already != null && already.holder == from && already.taskName == task) return false
        val mine = engine.currentClaim
        engine.setClaim(LinkClaim(task, now))
        engine.publish()                                                           // the claim is the answer the sender waits for
        if (mine != null && mine.taskName == task && now - mine.at <= CLAIM_FRESH_MS) return true   // already ringing this here
        activeRing = ActiveRing(from, cardId, task, now)
        bus.publish(Topics.WAKE_ALERT_REQUESTED, profile, CAPABILITY_ID)
        val holder = others.firstOrNull { it.userId == from }?.name ?: "another user"
        bus.publish(
            Topics.NOTIFICATION_POST_REQUESTED,
            NotificationContent(
                id = RING_NOTIFICATION_ID, channelId = RING_CHANNEL_ID, channelName = "Wake from another user",
                importance = NotificationImportance.HIGH, title = title,
                text = if (text.isBlank()) "From $holder" else "$text · from $holder",
                icon = NotificationIconKind.ALARM, ongoing = true, opensApp = true, alarmCategory = true,
                publicOnLockScreen = true, channelAudible = false,
                action = NotificationAction("Dismiss", RECEIVER_CLASS, ACTION_DISMISS_RING, RING_ACTION_CODE),
            ),
            CAPABILITY_ID,
        )
        return true
    }

    private suspend fun endRing() {
        val r = activeRing ?: return
        activeRing = null
        bus.publish(Topics.WAKE_ALERT_STOP_REQUESTED, Unit, CAPABILITY_ID)
        bus.publish(Topics.NOTIFICATION_CANCEL_REQUESTED, RING_NOTIFICATION_ID, CAPABILITY_ID)
        if (engine.currentClaim?.taskName == r.taskName) engine.setClaim(null)
        refreshOwn()
    }

    /** The Dismiss button of the notification: answers the wake card in the other user with Dismiss. */
    fun dismissRingFromNotification() {
        scope.launch {
            val r = activeRing ?: return@launch
            pressRemote(r.holder, r.cardId, "dismiss", false)
            endRing()
        }
    }

    private suspend fun pressRemote(user: Int, cardId: String, buttonId: String, long: Boolean) {
        engine.send(user, ACTION_CARD, listOf(cardId, buttonId, if (long) "1" else "0").joinToString(ARG_SEP))
        if (!engine.publish()) {
            problem = store.writeProblem() ?: engine.lastError
            publishStatus()
        }
    }

    private fun packRing(r: WakeHandOff) = listOf(r.taskName, r.title, r.text, r.profile, r.cardId).joinToString(ARG_SEP)

    private suspend fun onCardAction(action: CardAction) {
        val user = parseUser(action.cardId) ?: return
        if (action.cardId == cardId(user)) {
            if (action.buttonId != "stop" || action.long) return
            pressedAt[action.cardId] = clock.nowEpochMillis()
            engine.send(user, ACTION_STOP_ALARM)
            val ok = engine.publish()
            if (!ok) {
                problem = store.writeProblem() ?: engine.lastError
                publishStatus()
            }
            return
        }
        val original = parseOriginal(action.cardId) ?: return
        pressedAt[action.cardId] = clock.nowEpochMillis()
        pressRemote(user, original, action.buttonId, action.long)
        // Pressing anything on the wake I am ringing for silences it here at once.
        if (activeRing?.let { it.holder == user && it.cardId == original } == true) endRing()
    }

    // ── Cards and status ──────────────────────────────────────────────────────

    private fun alarmCard(id: String, from: LinkSnapshot, card: LinkCard) = CardSpec(
        id = id, kind = CardKind.ALARM, priority = CardPriority.ALARM,
        title = card.title,
        subtitle = "Ringing in ${from.name} · tap Stop to stop it there",
        clockEpochMs = card.sinceMs,
        buttons = listOf(CardButton("stop", "Stop", closeOnPress = true)),
        ignoresUserHide = true,
    )

    private suspend fun claimService(on: Boolean) {
        if (on) {
            bus.publish(
                Topics.FOREGROUND_SERVICE_START_REQUESTED,
                ForegroundServiceRequest(
                    ownerId = SERVICE_OWNER,
                    type = ForegroundServiceType.SPECIAL_USE,
                    content = NotificationContent(
                        id = NOTIFICATION_ID,
                        channelId = CHANNEL_ID,
                        channelName = "Cross-user cards",
                        importance = NotificationImportance.LOW,
                        title = "Cross-user cards are on",
                        text = "Watching for alarms ringing in the other users",
                        icon = NotificationIconKind.SYNC,
                        ongoing = true,
                        opensApp = true,
                    ),
                ),
                CAPABILITY_ID,
            )
        } else {
            bus.publish(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, SERVICE_OWNER, CAPABILITY_ID)
        }
    }

    private suspend fun publishStatus() {
        val status = UserLinkStatus(enabled = prefs.enabled, problem = problem, users = users)
        if (status == lastStatus) return
        lastStatus = status
        bus.publish(Topics.USER_LINK_STATUS_CHANGED, status, CAPABILITY_ID)
    }

    companion object {
        const val CAPABILITY_ID = "user-link"
        const val SERVICE_OWNER = "user-link"
        const val NOTIFICATION_ID = 7424
        const val CHANNEL_ID = "eevdf_user_link"
        const val POLL_MS = 2_000L
        const val HEARTBEAT_MS = 30_000L
        /** A card whose Stop was pressed comes back if the owner still rings this long after. */
        const val RESHOW_MS = 10_000L
        /** How often a waiting user looks for a claim from the users ahead of it. */
        const val CLAIM_POLL_MS = 100L
        /** After writing "I am ringing", how long to let a simultaneous claim of another user land before settling a tie. */
        const val CLAIM_SETTLE_MS = 150L
        /** A claim counts for the alarm that was claimed only this long after it was made. */
        const val CLAIM_FRESH_MS = 30_000L
        /** A claim nobody took back is dropped from my value after this long. */
        const val CLAIM_KEEP_MS = 120_000L
        const val ACTION_STOP_ALARM = "STOP_ALARM"
        const val ACTION_CARD = "CARD"
        const val ACTION_RING = "RING"
        const val ACTION_DISMISS_RING = "com.eevdf.scheduler.ACTION_USER_LINK_DISMISS_RING"
        const val RECEIVER_CLASS = "com.eevdf.capabilities.userlink.UserLinkActionReceiver"
        const val RING_NOTIFICATION_ID = 7425
        const val RING_ACTION_CODE = 7426
        const val RING_CHANNEL_ID = "eevdf_user_link_ring"
        /** Splits the parts of a command's argument; not a character a card id, a task name or a title can contain. */
        const val ARG_SEP = "\u001F"
        /** Writes a burst of card changes once. */
        const val SHARE_DEBOUNCE_MS = 250L
        const val RING_GRACE_MS = 5_000L
        /** A hand-off asked for longer ago than a step plus this was answered by the sender ringing itself. */
        const val RING_FRESH_SLACK_MS = 2_000L
        const val REMOTE_PREFIX = "remote:"
        private const val CARD_PREFIX = "remote:u"

        /** A card of user [userId] that is not its ringing alarm: `remote:u<id>:c:<its own card id>`. */
        internal fun genericId(userId: Int, original: String) = "$CARD_PREFIX$userId:c:$original"

        /** Its own card id, from a [genericId]; null for anything else. */
        internal fun parseOriginal(cardId: String): String? {
            if (!cardId.startsWith(CARD_PREFIX)) return null
            val rest = cardId.removePrefix(CARD_PREFIX).substringAfter(':', "")
            return if (rest.startsWith("c:")) rest.removePrefix("c:") else null
        }

        /** The one object of this process, so a notification button (a BroadcastReceiver) can reach it. */
        @Volatile internal var current: UserLinkController? = null

        internal fun cardId(userId: Int) = "$CARD_PREFIX$userId:alarm"

        internal fun parseUser(cardId: String): Int? =
            if (cardId.startsWith(CARD_PREFIX)) cardId.removePrefix(CARD_PREFIX).substringBefore(':').toIntOrNull() else null

        /** A scope the process keeps for the whole of its life, like the other bus subscribers. */
        internal fun defaultScope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
