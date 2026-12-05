package com.eevdf.capabilities.userlink

import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.contracts.RingingAlarm
import com.eevdf.kernel.eventbus.AlarmRingingEvent
import com.eevdf.kernel.eventbus.CardAction
import com.eevdf.kernel.eventbus.CardKind
import com.eevdf.kernel.eventbus.CardSpec
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.Topics
import com.eevdf.kernel.eventbus.UserLinkStatus
import com.eevdf.kernel.eventbus.WakeHandOff
import com.eevdf.kernel.eventbus.CardButton
import com.eevdf.kernel.eventbus.CardPriority
import com.eevdf.kernel.eventbus.CardStrip
import com.eevdf.kernel.eventbus.CardTint
import com.eevdf.kernel.eventbus.StripState
import com.eevdf.kernel.supervisor.Supervisor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Cross-user cards, end to end on the JVM: two simulated Android users, each with its own real event bus, sharing one
 * fake global-settings table. Android is the only thing replaced.
 */
class UserLinkTest {

    private val table = ConcurrentHashMap<String, String>()
    private val offset = AtomicLong(0L)
    private val clock = Clock { System.currentTimeMillis() + offset.get() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() { scope.cancel() }

    private inner class FakeStore(val userId: Int, val canWrite: Boolean) : LinkStore {
        val observers = CopyOnWriteArrayList<() -> Unit>()
        @Volatile override var lastError: String? = null
        override fun get(key: String) = table[key]
        override fun put(key: String, value: String): Boolean {
            if (!canWrite) { lastError = "SecurityException: not allowed"; return false }
            table[key] = value
            allObservers.forEach { it() }
            return true
        }
        override fun writeProblem() =
            if (canWrite) null else "adb shell pm grant --user $userId com.example android.permission.WRITE_SECURE_SETTINGS"
        override fun observe(onChange: () -> Unit): () -> Unit { allObservers.add(onChange); return { allObservers.remove(onChange) } }
    }
    private val allObservers = CopyOnWriteArrayList<() -> Unit>()
    private val STEP = 400L

    private inner class User(
        val id: Int,
        canWrite: Boolean = true,
        heartbeatMs: Long = 30_000L,
        startEnabled: Boolean = false,
        ringingNow: () -> RingingAlarm? = { null },
        foreground: Boolean = false,
        stepMs: Long = STEP,
    ) {
        val actions = CopyOnWriteArrayList<CardAction>()
        val alerts = CopyOnWriteArrayList<String>()
        val alertStops = CopyOnWriteArrayList<Unit>()
        val posts = CopyOnWriteArrayList<com.eevdf.kernel.eventbus.NotificationContent>()
        val cancels = CopyOnWriteArrayList<Int>()
        val isForeground = java.util.concurrent.atomic.AtomicBoolean(foreground)
        val bus = EventBus(Supervisor())
        val prefs = object : LinkPrefs { override var enabled = startEnabled }
        val shows = CopyOnWriteArrayList<CardSpec>()
        val hides = CopyOnWriteArrayList<String>()
        val alarmStops = CopyOnWriteArrayList<Unit>()
        val serviceStarts = CopyOnWriteArrayList<ForegroundServiceRequest>()
        val serviceStops = CopyOnWriteArrayList<String>()
        val statuses = CopyOnWriteArrayList<UserLinkStatus>()
        val controller: UserLinkController

        init {
            bus.subscribe(Topics.CARD_SHOW, "test") { shows.add(it) }
            bus.subscribe(Topics.CARD_HIDE, "test") { hides.add(it) }
            bus.subscribe(Topics.ALARM_STOP_REQUESTED, "test") { alarmStops.add(it) }
            bus.subscribe(Topics.FOREGROUND_SERVICE_START_REQUESTED, "test") { serviceStarts.add(it) }
            bus.subscribe(Topics.FOREGROUND_SERVICE_STOP_REQUESTED, "test") { serviceStops.add(it) }
            bus.subscribe(Topics.USER_LINK_STATUS_CHANGED, "test") { statuses.add(it) }
            bus.subscribe(Topics.CARD_ACTION, "test") { actions.add(it) }
            bus.subscribe(Topics.WAKE_ALERT_REQUESTED, "test") { alerts.add(it) }
            bus.subscribe(Topics.WAKE_ALERT_STOP_REQUESTED, "test") { alertStops.add(it) }
            bus.subscribe(Topics.NOTIFICATION_POST_REQUESTED, "test") { posts.add(it) }
            bus.subscribe(Topics.NOTIFICATION_CANCEL_REQUESTED, "test") { cancels.add(it) }
            controller = UserLinkController(
                bus = bus, clock = clock, scope = scope, store = FakeStore(id, canWrite), myUserId = id,
                userName = { "Phone · user $id" }, prefs = prefs, ringingNow = ringingNow,
                pollMs = 30L, heartbeatMs = heartbeatMs,
                foreground = { isForeground.get() }, stepMs = stepMs, ringGraceMs = 300L,
            )
        }

        fun enable() = runBlocking { bus.publish(Topics.USER_LINK_ENABLE_REQUESTED, true, "test") }
        fun disable() = runBlocking { bus.publish(Topics.USER_LINK_ENABLE_REQUESTED, false, "test") }
        fun ring(task: String, silent: Boolean = false) =
            runBlocking { bus.publish(Topics.ALARM_RINGING, AlarmRingingEvent(task, silent = silent), "alarm-ringer") }
        fun stopAlarm() = runBlocking { bus.publish(Topics.ALARM_STOPPED, "task", "alarm-ringer") }
        fun press(cardId: String) = runBlocking { bus.publish(Topics.CARD_ACTION, CardAction(cardId, "stop"), "timer-card") }
        fun status() = statuses.lastOrNull()
        fun showCard(spec: CardSpec) = runBlocking { bus.publish(Topics.CARD_SHOW, spec, "task-wake") }
        fun hideCard(id: String) = runBlocking { bus.publish(Topics.CARD_HIDE, id, "task-wake") }
        fun pressButton(cardId: String, buttonId: String, long: Boolean = false) =
            runBlocking { bus.publish(Topics.CARD_ACTION, CardAction(cardId, buttonId, long), "timer-card") }
        fun handOff(req: WakeHandOff): Pair<Boolean?, Long> {
            val t0 = System.currentTimeMillis()
            val answer = runBlocking { bus.request(Topics.USER_LINK_HAND_OFF_REQUESTED, req, "task-wake") }
            return answer to (System.currentTimeMillis() - t0)
        }
        fun startTimer() = runBlocking { bus.publish(Topics.TIMER_START_REQUESTED, Unit, "test") }
        /** The answer to "may this user ring?", and how long it took. */
        fun mayRing(task: String = "Study"): Pair<Boolean?, Long> {
            val t0 = System.currentTimeMillis()
            val answer = runBlocking { bus.request(Topics.USER_LINK_MAY_RING_REQUESTED, task, "alarm-ringer") }
            return answer to (System.currentTimeMillis() - t0)
        }
    }

    private fun eventually(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < until) { if (check()) return; Thread.sleep(15) }
        throw AssertionError("timed out waiting for: $what")
    }

    private fun both(): Pair<User, User> {
        val owner = User(1); val viewer = User(0)
        owner.enable(); viewer.enable()
        return owner to viewer
    }

    // ── The wire format ───────────────────────────────────────────────────────

    @Test fun `a snapshot survives a title with bars, percent signs and line breaks`() {
        val s = LinkSnapshot(
            userId = 10, name = "Pixel | user 10", rev = 7, sentAt = 123L,
            cards = listOf(LinkCard("ALARM", "50% | done\nnow", 99L)),
            commands = listOf(LinkCommand("10-1-0", 0, "STOP_ALARM", 55L)),
            acks = listOf("0-5-1", "0-6-2"),
        )
        assertEquals(s, LinkCodec.decode(10, LinkCodec.encode(s)))
        assertTrue("fits a settings value easily", LinkCodec.encode(s).length < 300)
    }

    @Test fun `damaged or foreign values are ignored`() {
        assertNull(LinkCodec.decode(1, "garbage"))
        assertNull(LinkCodec.decode(1, "v2|1|2|n"))
        assertNull(LinkCodec.decode(1, "v1|x|2|n"))
        assertNull(LinkCodec.decode(1, ""))
        assertNull(LinkCodec.decode(1, null))
        assertEquals(setOf(0, 10), LinkCodec.parseRegistry("10, 0,x,-3,10"))
    }

    // ── An alarm in one user shows in the other, and Stop comes back ──────────

    @Test fun `an alarm ringing in one user shows as a Stop card in the other, and goes when it stops`() {
        val (owner, viewer) = both()
        owner.ring("Write report")
        eventually("the viewer got the card") { viewer.shows.isNotEmpty() }
        val card = viewer.shows.last()
        assertEquals("remote:u1:alarm", card.id)
        assertEquals(CardKind.ALARM, card.kind)
        assertEquals("Write report", card.title)
        assertTrue(card.subtitle, card.subtitle.contains("user 1"))
        assertEquals(listOf("stop"), card.buttons.map { it.id })
        assertTrue("it counts up from when it started", card.clockEpochMs in 1L..clock.nowEpochMillis())
        assertTrue(owner.shows.isEmpty())              // the owner never gets a card for its own alarm

        owner.stopAlarm()
        eventually("the viewer's card went") { "remote:u1:alarm" in viewer.hides }
    }

    @Test fun `Stop pressed in the viewer stops the alarm where it rings, once, and the card does not flicker back`() {
        val (owner, viewer) = both()
        owner.ring("Write report")
        eventually("card shown") { viewer.shows.isNotEmpty() }
        val shownBefore = viewer.shows.size

        viewer.press("remote:u1:alarm")
        eventually("the owner was told to stop") { owner.alarmStops.size == 1 }
        owner.stopAlarm()                               // what alarm-ringer does in answer
        eventually("the viewer's card went") { "remote:u1:alarm" in viewer.hides }
        Thread.sleep(200)
        assertEquals("stopped exactly once", 1, owner.alarmStops.size)
        assertEquals("no second card appeared", shownBefore, viewer.shows.size)
    }

    @Test fun `a command is carried out once even though it stays in the sender's value for a while`() {
        val (owner, viewer) = both()
        owner.ring("Write report")
        eventually("card shown") { viewer.shows.isNotEmpty() }
        viewer.press("remote:u1:alarm")
        eventually("stopped") { owner.alarmStops.size == 1 }
        Thread.sleep(300)                                // many polls pass with the command still there or acked
        assertEquals(1, owner.alarmStops.size)
    }

    @Test fun `a command that is too old is ignored`() {
        val owner = User(1); owner.enable(); owner.ring("Write report")
        // A forged / stale command, written 5 minutes ago by user 0.
        val old = LinkSnapshot(0, "Phone · user 0", 1, clock.nowEpochMillis(), emptyList(),
            listOf(LinkCommand("0-old-0", 1, "STOP_ALARM", clock.nowEpochMillis() - 300_000L)), emptyList())
        table[LinkCodec.key(0)] = LinkCodec.encode(old)
        table[LinkCodec.REGISTRY_KEY] = "0,1"
        Thread.sleep(300)
        assertTrue(owner.alarmStops.isEmpty())
    }

    @Test fun `a viewer whose Stop never arrived gets the card back`() {
        val owner = User(1); val viewer = User(0)
        owner.enable(); viewer.enable()
        owner.ring("Write report")
        eventually("card shown") { viewer.shows.isNotEmpty() }
        val before = viewer.shows.size
        // The owner is "deaf": remove its listener by making the command vanish before it can read it.
        viewer.press("remote:u1:alarm")
        table.remove(LinkCodec.key(0))                  // the command is lost
        offset.addAndGet(UserLinkController.RESHOW_MS + 1_000L)
        eventually("card is shown again") { viewer.shows.size > before }
    }

    // ── A killed owner, and the heartbeat ─────────────────────────────────────

    @Test fun `a card whose owner stopped refreshing disappears`() {
        val (owner, viewer) = both()
        owner.ring("Write report")
        eventually("card shown") { viewer.shows.isNotEmpty() }
        // The owner process dies: nothing refreshes its value any more. Time passes.
        owner.disable()                                  // stops its loop (a killed process would simply stop)
        eventually("the clean switch-off was seen") { "remote:u1:alarm" in viewer.hides }
        val shownBefore = viewer.shows.size
        // What a killed process leaves behind: its last value, still saying "ringing", never refreshed again.
        table[LinkCodec.key(1)] = LinkCodec.encode(
            LinkSnapshot(1, "Phone · user 1", 99, clock.nowEpochMillis(), listOf(LinkCard("ALARM", "Write report", 1L)), emptyList(), emptyList())
        )
        // A killed process never left the registry (a clean switch-off does), so it is still listed.
        table[LinkCodec.REGISTRY_KEY] = LinkCodec.formatRegistry(LinkCodec.parseRegistry(table[LinkCodec.REGISTRY_KEY]) + 1)
        eventually("the leftover card shows while it is fresh") { viewer.shows.size > shownBefore }
        viewer.hides.clear()
        offset.addAndGet(LinkEngine.STALE_MS + 5_000L)
        eventually("card hidden as stale") { "remote:u1:alarm" in viewer.hides }
    }

    @Test fun `an owner that is still ringing refreshes its value so a long ring is not mistaken for a dead owner`() {
        val owner = User(1, heartbeatMs = 60L); val viewer = User(0)
        owner.enable(); viewer.enable()
        owner.ring("Write report")
        eventually("card shown") { viewer.shows.isNotEmpty() }
        viewer.hides.clear()
        repeat(3) {
            offset.addAndGet(60_000L)                    // three minutes in total, in steps
            val after = clock.nowEpochMillis()
            // A write already under way when the clock jumped carries the old time; wait for one written after it.
            eventually("heartbeat after step ${it + 1}") { LinkCodec.decode(1, table[LinkCodec.key(1)])!!.sentAt >= after }
        }
        Thread.sleep(150)
        assertTrue("still shown", viewer.hides.isEmpty())
    }

    // ── Off by default, on and off ────────────────────────────────────────────

    @Test fun `nothing is shared while the switch is off`() {
        val owner = User(1); val viewer = User(0); viewer.enable()
        owner.ring("Write report")
        Thread.sleep(250)
        assertTrue(viewer.shows.isEmpty())
        assertNull(table[LinkCodec.key(1)])
        assertEquals(false, owner.status()?.enabled ?: false)
    }

    @Test fun `switching on while an alarm already rings shares it at once`() {
        val viewer = User(0); viewer.enable()
        val owner = User(1, ringingNow = { RingingAlarm("Write report", "DEFAULT", System.currentTimeMillis() - 5_000L) })
        owner.enable()
        eventually("shared") { viewer.shows.isNotEmpty() }
        assertEquals("Write report", viewer.shows.last().title)
        assertTrue("it counts from when it really started", viewer.shows.last().clockEpochMs < System.currentTimeMillis() - 4_000L)
    }

    @Test fun `switching off takes the card away from the others and releases the service`() {
        val (owner, viewer) = both()
        owner.ring("Write report")
        eventually("card shown") { viewer.shows.isNotEmpty() }
        owner.disable()
        eventually("card gone") { "remote:u1:alarm" in viewer.hides }
        assertEquals(listOf("user-link"), owner.serviceStops)
        assertEquals(false, owner.prefs.enabled)
        // Status events are delivered by the bus without a fixed order, so look for the report instead of the last one.
        eventually("off reported") { owner.statuses.any { !it.enabled } }
    }

    @Test fun `a silent alarm, ringing on another phone, is not shared`() {
        val (owner, viewer) = both()
        owner.ring("Write report", silent = true)
        Thread.sleep(250)
        assertTrue(viewer.shows.isEmpty())
    }

    @Test fun `a switch left on is resumed when the process starts`() {
        val viewer = User(0, startEnabled = true)
        val owner = User(1, startEnabled = true)
        owner.ring("Write report")
        eventually("resumed without any request") { viewer.shows.isNotEmpty() }
    }

    // ── The service, the permission, the status ───────────────────────────────

    @Test fun `while on it holds a foreground service with no time limit`() {
        val u = User(1); u.enable()
        eventually("claimed") { u.serviceStarts.isNotEmpty() }
        val req = u.serviceStarts.last()
        assertEquals("user-link", req.ownerId)
        assertEquals(ForegroundServiceType.SPECIAL_USE, req.type)
        assertEquals(UserLinkController.NOTIFICATION_ID, req.content.id)
    }

    @Test fun `Android refusing the service is reported`() {
        val u = User(1); u.enable()
        runBlocking { u.bus.publish(Topics.FOREGROUND_SERVICE_REFUSED, "user-link", "foreground-service") }
        eventually("problem shown") { u.statuses.any { it.problem?.contains("would not keep") == true } }
    }

    @Test fun `without the adb permission the status says what to run, and cards are still received`() {
        val owner = User(1); val viewer = User(0, canWrite = false)
        owner.enable(); viewer.enable()
        owner.ring("Write report")
        eventually("received without permission") { viewer.shows.isNotEmpty() }
        eventually("the adb command is reported") { viewer.statuses.any { it.problem?.contains("adb shell pm grant --user 0") == true } }
    }

    @Test fun `a registration lost to a simultaneous write comes back`() {
        val (owner, viewer) = both()
        table[LinkCodec.REGISTRY_KEY] = "0"              // the owner's entry was overwritten
        owner.ring("Write report")
        eventually("shared anyway") { viewer.shows.isNotEmpty() }
    }

    @Test fun `the other users that are seen are listed in the status`() {
        val (_, viewer) = both()
        eventually("owner listed") { viewer.statuses.any { it.users == listOf("Phone · user 1") } }
    }

    // ── One user rings ────────────────────────────────────────────────────────

    private fun ask(vararg users: User, task: String = "Study"): List<Pair<Boolean?, Long>> {
        val results = arrayOfNulls<Pair<Boolean?, Long>>(users.size)
        val threads = users.mapIndexed { i, u -> Thread { results[i] = u.mayRing(task) }.also { it.start() } }
        threads.forEach { it.join() }
        return results.map { it!! }
    }

    @Test fun `a snapshot carries who the user is and what it claims, and an older value without them still reads`() {
        val s = LinkSnapshot(
            userId = 3, name = "n", rev = 1, sentAt = 5L, cards = emptyList(), commands = emptyList(), acks = emptyList(),
            foreground = true, lastRunAt = 777L, claim = LinkClaim("Study | now", 888L),
        )
        assertEquals(s, LinkCodec.decode(3, LinkCodec.encode(s)))
        val old = LinkCodec.decode(3, "v1|1|5|n\nC|ALARM|9|t")!!
        assertEquals(false, old.foreground); assertEquals(0L, old.lastRunAt); assertNull(old.claim)
        assertEquals(1, old.cards.size)
    }

    @Test fun `the foreground user rings first, then the one that ran the timer last, then the lowest id`() {
        val a = RingCandidate(2, foreground = false, lastRunAt = 100)
        val b = RingCandidate(1, foreground = false, lastRunAt = 900)
        val c = RingCandidate(0, foreground = true, lastRunAt = 1)
        val d = RingCandidate(5, foreground = false, lastRunAt = 900)
        assertEquals(listOf(0, 1, 5, 2), RingRanking.order(listOf(a, b, c, d)).map { it.userId })
    }

    @Test fun `waiting steps - foreground at once, the others one step per rank, never more than the cap`() {
        val fg = RingCandidate(0, true, 0)
        val u1 = RingCandidate(1, false, 50)
        val u2 = RingCandidate(2, false, 10)
        val u3 = RingCandidate(3, false, 5)
        val u4 = RingCandidate(4, false, 1)
        assertEquals(0, RingRanking.waitSteps(fg, listOf(u1, u2)))
        // nobody else is marked foreground: the best-ranked still leaves the first step to the foreground user
        assertEquals(1, RingRanking.waitSteps(u1, listOf(u2, u3)))
        assertEquals(2, RingRanking.waitSteps(u2, listOf(u1, u3)))
        // another is marked foreground: it holds rank 0, so the best of the rest waits one step
        assertEquals(1, RingRanking.waitSteps(u1, listOf(fg, u2)))
        assertEquals(2, RingRanking.waitSteps(u2, listOf(fg, u1)))
        assertEquals(com.eevdf.kernel.eventbus.UserLinkRing.MAX_STEPS, RingRanking.waitSteps(u4, listOf(fg, u1, u2, u3)))
    }

    @Test fun `with the foreground user ringing, the other user is told to stay silent`() {
        val fg = User(0, foreground = true); val bg = User(1)
        fg.enable(); bg.enable()
        val (a, b) = ask(fg, bg)
        assertEquals(true, a.first)
        assertEquals(false, b.first)
        assertTrue("the foreground user rings at once (${a.second} ms)", a.second < STEP)
        assertTrue("the other one is told as soon as the claim shows, not after the whole wait (${b.second} ms)", b.second < STEP * 3 / 2 + 500)
    }

    @Test fun `when the foreground user is not running the link, the other user rings after one step`() {
        val fg = User(0, foreground = true)        // switch left off: it will ring by itself, nobody can tell
        val bg = User(1); bg.enable()
        val (answer, took) = bg.mayRing()
        assertEquals(true, answer)
        assertTrue("it waited its step ($took ms)", took >= STEP - 50)
        assertEquals("a user with the link off answers at once", true, fg.mayRing().first)
    }

    @Test fun `with nobody in front the user that ran the timer last rings, the other stays silent`() {
        val ran = User(0); val other = User(1)
        ran.enable(); other.enable()
        ran.startTimer()                            // `ran` ran the timer last
        eventually("its presence is written") { table.values.any { it.contains("\nP|0|") && !it.contains("\nP|0|0") } }
        val (a, b) = ask(ran, other)
        assertEquals(true, a.first)
        assertEquals(false, b.first)
    }

    @Test fun `a user that never answers does not stop the alarm - the next one rings after its wait`() {
        // user 1 is in front but its process is gone: its snapshot says foreground, nothing is ever claimed
        val ghost = User(1, foreground = true); ghost.enable()
        val bg = User(0); bg.enable()
        ghost.controller.notifyPresenceChanged()
        eventually("the ghost's hint is written") { table.values.any { it.contains("\nP|1|") } }
        val (answer, took) = bg.mayRing()
        assertEquals(true, answer)
        assertTrue("it waited for the user in front first ($took ms)", took >= STEP - 50)
    }

    @Test fun `two users that both think they are in front never both ring`() {
        repeat(5) { round ->
            table.clear()
            val a = User(10 + round * 2, foreground = true); val b = User(11 + round * 2, foreground = true)
            a.enable(); b.enable()
            eventually("both are registered") { LinkCodec.parseRegistry(table[LinkCodec.REGISTRY_KEY]).containsAll(listOf(a.id, b.id)) }
            val results = ask(a, b, task = "Round $round")
            assertEquals("exactly one rings: $results", 1, results.count { it.first == true })
        }
    }

    @Test fun `a claim is for that alarm only, and is gone once the alarm stops`() {
        val fg = User(0, foreground = true); val bg = User(1)
        fg.enable(); bg.enable()
        assertEquals(true, fg.mayRing("A").first)
        assertEquals("another alarm is not silenced", true, bg.mayRing("B").first)
        fg.stopAlarm()
        eventually("the claim is withdrawn") { table[LinkCodec.key(0)]?.contains("\nR|") == false }
        // the next ring of the same task: the foreground user claims again and the other is silent again
        val (x, y) = ask(fg, bg, task = "A")
        assertEquals(true, x.first); assertEquals(false, y.first)
    }

    @Test fun `a claim from long ago does not silence a new alarm`() {
        val fg = User(0, foreground = true); val bg = User(1)
        fg.enable(); bg.enable()
        assertEquals(true, fg.mayRing("A").first)
        offset.addAndGet(UserLinkController.CLAIM_FRESH_MS + 1_000)
        val (answer, _) = bg.mayRing("A")
        assertEquals(true, answer)
    }

    @Test fun `with the switch off the answer is yes at once and nothing is claimed`() {
        val u = User(0, foreground = true)
        val (answer, took) = u.mayRing()
        assertEquals(true, answer)
        assertTrue(took < 200)
        assertNull(table[LinkCodec.key(0)])
    }

    @Test fun `when the claim cannot be written the user rings anyway`() {
        val u = User(0, canWrite = false, foreground = true); u.enable()
        assertEquals(true, u.mayRing().first)
    }

    @Test fun `a user that switches off leaves the registry, so the others no longer wait for it`() {
        val a = User(0); val b = User(1)
        a.enable(); b.enable()
        eventually("both registered") { LinkCodec.parseRegistry(table[LinkCodec.REGISTRY_KEY]) == setOf(0, 1) }
        b.disable()
        eventually("the registry forgets user 1") { LinkCodec.parseRegistry(table[LinkCodec.REGISTRY_KEY]) == setOf(0) }
    }

    // ── Every card, and the wake that rings where the person is ───────────────

    private fun timerCard(title: String = "Write report", clock: Long = 5_000_000L) = CardSpec(
        id = "timer", kind = CardKind.TIMER, priority = CardPriority.TIMER, title = title, subtitle = "Study",
        clockEpochMs = clock, clockText = "12:00",
        strip = CardStrip(listOf(StripState.QUOTA, StripState.WAIT), blinkSegment = 3, blinkFast = true),
        buttons = listOf(
            CardButton("next", "Next"),
            CardButton("startpause", "Pause", tint = CardTint.YELLOW, longPressId = "startpause-long"),
            CardButton("int", "INT", textColorHex = "#FF0000", enabled = false),
        ),
    )

    private fun wakeCard(title: String = "Maths class") = CardSpec(
        id = "wake", kind = CardKind.WAKE, priority = CardPriority.WAKE, title = title, subtitle = "wants to preempt",
        buttons = listOf(CardButton("dismiss", "Dismiss", closeOnPress = true), CardButton("primary", "Preempt", tint = CardTint.RED, closeOnPress = true)),
        ignoresUserHide = true,
    )

    private fun remoteShows(u: User) = u.shows.filter { it.id.startsWith("remote:") }

    @Test fun `a card with every field, and a command with an argument, survive the wire`() {
        val s = LinkSnapshot(
            userId = 3, name = "n", rev = 1, sentAt = 5L, cards = emptyList(),
            commands = listOf(LinkCommand("3-1-0", 0, "CARD", 9L, "timer\u001Fstartpause\u001F0")),
            acks = emptyList(), shared = listOf(timerCard("A | 50%\nB"), wakeCard()),
        )
        assertEquals(s, LinkCodec.decode(3, LinkCodec.encode(s)))
        assertTrue("an older value (no card lines) still reads", LinkCodec.decode(3, "v1|1|5|n")!!.shared.isEmpty())
    }

    @Test fun `a card one user shows appears in the other with its buttons, and goes when it is hidden`() {
        val (holder, viewer) = both()
        holder.showCard(timerCard())
        eventually("the viewer got the timer card") { remoteShows(viewer).isNotEmpty() }
        val c = remoteShows(viewer).last()
        assertEquals("remote:u1:c:timer", c.id)
        assertEquals(CardKind.TIMER, c.kind)
        assertEquals(timerCard().buttons, c.buttons)
        assertEquals(timerCard().strip, c.strip)
        assertEquals(5_000_000L, c.clockEpochMs)
        assertTrue(c.subtitle, c.subtitle.contains("Study") && c.subtitle.contains("user 1"))
        holder.showCard(timerCard(title = "Write report", clock = 6_000_000L))
        eventually("the change travels") { remoteShows(viewer).any { it.clockEpochMs == 6_000_000L } }
        holder.hideCard("timer")
        eventually("the card goes") { "remote:u1:c:timer" in viewer.hides }
    }

    @Test fun `a button pressed on a mirrored card is answered on the holder as its own card`() {
        val (holder, viewer) = both()
        holder.showCard(timerCard())
        eventually("shown") { remoteShows(viewer).isNotEmpty() }
        viewer.pressButton("remote:u1:c:timer", "startpause")
        eventually("the holder got the press") { holder.actions.any { it == CardAction("timer", "startpause", false) } }
        viewer.pressButton("remote:u1:c:timer", "startpause-long", long = true)
        eventually("a long press too") { holder.actions.any { it == CardAction("timer", "startpause-long", true) } }
        assertTrue("the press is not sent back to the viewer's own bus", viewer.actions.none { !it.cardId.startsWith("remote:") })
    }

    @Test fun `a press for a card that is already gone is dropped`() {
        val (holder, viewer) = both()
        holder.showCard(timerCard())
        eventually("shown") { remoteShows(viewer).isNotEmpty() }
        holder.hideCard("timer")
        eventually("gone") { "remote:u1:c:timer" in viewer.hides }
        viewer.pressButton("remote:u1:c:timer", "startpause")
        Thread.sleep(400)
        assertTrue(holder.actions.none { it.cardId == "timer" })
    }

    @Test fun `a card the viewer has itself is not shown twice, and remote cards are never shared back`() {
        val (holder, viewer) = both()
        viewer.showCard(timerCard())                       // the same timer, synced into this user
        holder.showCard(timerCard())
        holder.showCard(wakeCard())
        eventually("the wake card arrives") { remoteShows(viewer).any { it.kind == CardKind.WAKE } }
        assertTrue("no second timer card", remoteShows(viewer).none { it.kind == CardKind.TIMER })
        Thread.sleep(300)
        assertTrue("the viewer shares nothing it only mirrors", table[LinkCodec.key(0)]?.contains("remote:") != true)
    }

    @Test fun `the expired-alarm card is carried by its own path, not shared a second time`() {
        val (holder, _) = both()
        holder.showCard(CardSpec("alarm", CardKind.ALARM, CardPriority.ALARM, "Done", buttons = listOf(CardButton("stop", "Stop"))))
        Thread.sleep(500)
        assertTrue(table[LinkCodec.key(1)]?.contains("\nK|") != true)
    }

    @Test fun `a wake held by a user the person is not in rings in the user they are in, and shows its card there`() {
        val holder = User(1); val front = User(0, foreground = true)
        holder.enable(); front.enable()
        holder.showCard(wakeCard())
        eventually("the front user's hint is written") { table[LinkCodec.key(0)]?.contains("\nP|1|") == true }
        val (answer, took) = holder.handOff(WakeHandOff("Maths class", "Maths class", "wants to preempt", "ALARM", "wake"))
        assertEquals("the holder stays silent", true, answer)
        assertTrue("took $took ms", took < STEP)
        // The claim is the answer the holder waits for; the sound and the notification follow it a moment later.
        eventually("the front user rings") { front.alerts == listOf("ALARM") && front.posts.size == 1 }
        assertTrue(holder.alerts.isEmpty())
        assertEquals("Maths class", front.posts.single().title)
        eventually("the card shows there") { remoteShows(front).any { it.kind == CardKind.WAKE } }
    }

    @Test fun `Preempt pressed in the front user reaches the wake and silences the alert there`() {
        val holder = User(1); val front = User(0, foreground = true)
        holder.enable(); front.enable()
        holder.showCard(wakeCard())
        eventually("hint") { table[LinkCodec.key(0)]?.contains("\nP|1|") == true }
        assertEquals(true, holder.handOff(WakeHandOff("Maths class", "Maths class", "x", "ALARM", "wake")).first)
        eventually("card shown") { remoteShows(front).any { it.kind == CardKind.WAKE } }
        front.pressButton("remote:u1:c:wake", "primary")
        eventually("the wake got Preempt") { holder.actions.any { it == CardAction("wake", "primary", false) } }
        eventually("the alert stopped in the front user") { front.alertStops.isNotEmpty() && front.cancels.isNotEmpty() }
    }

    @Test fun `the notification's Dismiss answers the wake with Dismiss`() {
        val holder = User(1); val front = User(0, foreground = true)
        holder.enable(); front.enable()
        holder.showCard(wakeCard())
        eventually("hint") { table[LinkCodec.key(0)]?.contains("\nP|1|") == true }
        assertEquals(true, holder.handOff(WakeHandOff("Maths class", "Maths class", "x", "ALARM", "wake")).first)
        front.controller.dismissRingFromNotification()
        eventually("the wake got Dismiss") { holder.actions.any { it == CardAction("wake", "dismiss", false) } }
        eventually("the alert stopped") { front.alertStops.isNotEmpty() }
    }

    @Test fun `the alert stops by itself when the wake is answered on its own user`() {
        val holder = User(1); val front = User(0, foreground = true)
        holder.enable(); front.enable()
        holder.showCard(wakeCard())
        eventually("hint") { table[LinkCodec.key(0)]?.contains("\nP|1|") == true }
        assertEquals(true, holder.handOff(WakeHandOff("Maths class", "Maths class", "x", "ALARM", "wake")).first)
        eventually("card shown") { remoteShows(front).any { it.kind == CardKind.WAKE } }
        holder.hideCard("wake")                            // Dismissed on the phone's other user
        eventually("the alert stopped") { front.alertStops.isNotEmpty() && front.cancels.isNotEmpty() }
    }

    @Test fun `a wake held by the user in front rings there and says so`() {
        val front = User(0, foreground = true); front.enable()
        val (answer, _) = front.handOff(WakeHandOff("Maths class", "t", "x", "ALARM", "wake"))
        assertEquals(false, answer)
        eventually("it claims the wake") { table[LinkCodec.key(0)]?.contains("\nR|") == true }
    }

    @Test fun `with nobody known to be in front the holder rings`() {
        val holder = User(1); holder.enable()
        val other = User(0); other.enable()
        val (answer, took) = holder.handOff(WakeHandOff("Maths class", "t", "x", "ALARM", "wake"))
        assertEquals(false, answer)
        assertTrue(took < STEP)
    }

    @Test fun `when the user in front does not answer the holder rings and the request is withdrawn`() {
        val holder = User(1); holder.enable()
        // A user that was in front and is gone: its hint says foreground, nothing will ever answer.
        table[LinkCodec.key(7)] = LinkCodec.encode(
            LinkSnapshot(7, "ghost", 1, clock.nowEpochMillis(), emptyList(), emptyList(), emptyList(), foreground = true)
        )
        table[LinkCodec.REGISTRY_KEY] = LinkCodec.formatRegistry(LinkCodec.parseRegistry(table[LinkCodec.REGISTRY_KEY]) + 7)
        val (answer, took) = holder.handOff(WakeHandOff("Maths class", "t", "x", "ALARM", "wake"))
        assertEquals(false, answer)
        assertTrue("it waited its step ($took ms)", took >= STEP - 50)
        eventually("the request is taken back") { table[LinkCodec.key(1)]?.contains("\nM|") == false }
    }

    @Test fun `a wake another user already rings is not handed over a second time`() {
        val holder = User(1); val front = User(0, foreground = true)
        holder.enable(); front.enable()
        assertEquals(false, front.handOff(WakeHandOff("Maths class", "t", "x", "ALARM", "wake")).first)   // same wake heard in front too
        eventually("claimed") { table[LinkCodec.key(0)]?.contains("\nR|") == true }
        val (answer, took) = holder.handOff(WakeHandOff("Maths class", "t", "x", "ALARM", "wake"))
        assertEquals(true, answer)
        assertTrue(took < 300)
        assertTrue(front.alerts.isEmpty())
    }

    @Test fun `with the switch off a wake is not handed over`() {
        val holder = User(1)
        assertEquals(false, holder.handOff(WakeHandOff("Maths class", "t", "x", "ALARM", "wake")).first)
    }
}
