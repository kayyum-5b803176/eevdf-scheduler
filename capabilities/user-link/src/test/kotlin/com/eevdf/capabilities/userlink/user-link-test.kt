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

    private inner class User(
        val id: Int,
        canWrite: Boolean = true,
        heartbeatMs: Long = 30_000L,
        startEnabled: Boolean = false,
        ringingNow: () -> RingingAlarm? = { null },
    ) {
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
            controller = UserLinkController(
                bus = bus, clock = clock, scope = scope, store = FakeStore(id, canWrite), myUserId = id,
                userName = { "Phone · user $id" }, prefs = prefs, ringingNow = ringingNow,
                pollMs = 30L, heartbeatMs = heartbeatMs,
            )
        }

        fun enable() = runBlocking { bus.publish(Topics.USER_LINK_ENABLE_REQUESTED, true, "test") }
        fun disable() = runBlocking { bus.publish(Topics.USER_LINK_ENABLE_REQUESTED, false, "test") }
        fun ring(task: String, silent: Boolean = false) =
            runBlocking { bus.publish(Topics.ALARM_RINGING, AlarmRingingEvent(task, silent = silent), "alarm-ringer") }
        fun stopAlarm() = runBlocking { bus.publish(Topics.ALARM_STOPPED, "task", "alarm-ringer") }
        fun press(cardId: String) = runBlocking { bus.publish(Topics.CARD_ACTION, CardAction(cardId, "stop"), "timer-card") }
        fun status() = statuses.lastOrNull()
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
            val rev = LinkCodec.decode(1, table[LinkCodec.key(1)])!!.rev
            eventually("heartbeat after step ${it + 1}") { LinkCodec.decode(1, table[LinkCodec.key(1)])!!.rev > rev }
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
        assertEquals(false, owner.status()?.enabled)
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
        eventually("problem shown") { u.status()?.problem?.contains("would not keep") == true }
    }

    @Test fun `without the adb permission the status says what to run, and cards are still received`() {
        val owner = User(1); val viewer = User(0, canWrite = false)
        owner.enable(); viewer.enable()
        owner.ring("Write report")
        eventually("received without permission") { viewer.shows.isNotEmpty() }
        val problem = viewer.status()?.problem
        assertNotNull(problem)
        assertTrue(problem!!, problem.contains("adb shell pm grant --user 0"))
    }

    @Test fun `a registration lost to a simultaneous write comes back`() {
        val (owner, viewer) = both()
        table[LinkCodec.REGISTRY_KEY] = "0"              // the owner's entry was overwritten
        owner.ring("Write report")
        eventually("shared anyway") { viewer.shows.isNotEmpty() }
    }

    @Test fun `the other users that are seen are listed in the status`() {
        val (_, viewer) = both()
        eventually("owner listed") { viewer.status()?.users == listOf("Phone · user 1") }
    }
}
