package com.eevdf.capabilities.buslog

import com.eevdf.capabilities.designsystem.screens.RowTone
import com.eevdf.capabilities.buslog.PacketSheet.Part
import com.eevdf.kernel.network.LevelStats
import com.eevdf.kernel.network.LineStats
import com.eevdf.kernel.network.Priority
import com.eevdf.kernel.network.ResourceProfile
import com.eevdf.kernel.network.RouteStats
import com.eevdf.kernel.network.SeenQuestion
import com.eevdf.kernel.network.SocketState
import com.eevdf.kernel.network.SocketStats
import com.eevdf.kernel.supervisor.CapabilityHealth
import com.eevdf.kernel.supervisor.HealthMonitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkMapTest {

    private val levels = listOf(
        LevelStats("core", 1204, 3),
        LevelStats("alarm-ringer/manifest.kt", 612, 0, 0, 0), LevelStats("alarm-ringer/ring/ring-switch.kt", 88, 0), LevelStats("alarm-ringer/schedule/schedule-switch.kt", 41, 0),
        LevelStats("multi-device-sync/manifest.kt", 88, 2, 1, 2), LevelStats("multi-device-sync/logic/logic-switch.kt", 88, 0),
        LevelStats("storage/manifest.kt", 9, 0),
    )
    private val nodes = listOf(
        RouteStats("alarm-ringer.sound.start", 30, 0, folder = "ring"), RouteStats("alarm-ringer.saved-timer.plan", 41, 0, folder = "schedule"),
        RouteStats("multi-device-sync.ring.check", 88, 1, 2, 1, "logic"), RouteStats("storage.mode", 9, 0),
    )
    private val profiles = mapOf(
        "alarm-ringer" to ResourceProfile(Priority.CRITICAL), "multi-device-sync" to ResourceProfile(Priority.BULK, 4, 8),
    )
    private val health = mapOf("storage" to HealthMonitor.Status(CapabilityHealth.UNAVAILABLE, 3))

    private fun model() = NetworkMap.build(levels, nodes, { profiles[it] ?: ResourceProfile() }, health)
    private fun rows() = NetworkMap.rows(model())

    @Test
    fun `the core comes first and sums the whole network`() {
        val core = rows().first()
        assertEquals("● core", core.title)
        assertEquals("1201 passed · 3 refused", core.metric)
        assertEquals("3 routers · 3 switches · 4 nodes", core.info)
    }

    @Test
    fun `routers with problems come first, then the rest by name`() {
        assertEquals(listOf("● core", "● storage", "● multi-device-sync", "● alarm-ringer"), rows().map { it.title })
    }

    @Test
    fun `a healthy router is a dot with its counts, its size and its priority`() {
        val row = rows().first { it.service == "alarm-ringer" }
        assertEquals("612 in · 0 refused · 0 waiting", row.metric)
        assertEquals("2 switches · 2 nodes · critical", row.info)
        assertEquals("", row.note)
    }

    @Test
    fun `a router that refused or lost packets is marked and says why`() {
        val row = rows().first { it.service == "multi-device-sync" }
        assertEquals(NetworkMap.Level.ATTENTION, row.level)
        assertEquals("88 in · 2 refused · 1 waiting", row.metric)
        assertEquals("1 switch · 1 node · bulk, 4 at once", row.info)
        assertEquals("2 refused as busy · 1 waiting · 1 failed · 2 never answered · 1 bad requests", row.note)
    }

    @Test
    fun `a quarantined router is a problem and says the core refuses its packets`() {
        val row = rows().first { it.service == "storage" }
        assertEquals(NetworkMap.Level.PROBLEM, row.level)
        assertEquals("quarantined", row.metric)
        assertEquals("0 switches · 1 node", row.info)
        assertEquals("Quarantined after 3 failures in a row: the core refuses its packets", row.note)
    }

    @Test
    fun `a router sheet lists its switches with their nodes and marks a troubled node`() {
        val sheet = NetworkMap.routerSheet(model().routers.first { it.service == "multi-device-sync" })
        assertEquals("multi-device-sync", (sheet.first() as Part.Title).text)
        val labels = sheet.filterIsInstance<Part.Label>().map { it.text }
        assertEquals(listOf("Switch logic · 88 in · 0 dropped"), labels)
        val lines = sheet.filterIsInstance<Part.Line>().associate { it.label to it.value }
        assertEquals("88 got · 1 failed · 2 lost · 1 bad", lines["● ring.check"])
        assertEquals("bulk (waits behind the others)", lines["Priority"])
        assertEquals("4 at once · 8 waiting", lines["Slots"])
    }

    @Test
    fun `a node in the top folder sits under a no-switch heading`() {
        val sheet = NetworkMap.routerSheet(model().routers.first { it.service == "storage" })
        assertTrue(sheet.filterIsInstance<Part.Label>().any { it.text == "Top folder (no switch)" })
        assertTrue(sheet.filterIsInstance<Part.Note>().any { it.text.startsWith("● Quarantined") })
    }

    @Test
    fun `the core sheet lists every router with its counts`() {
        val sheet = NetworkMap.coreSheet(model())
        val lines = sheet.filterIsInstance<Part.Line>().map { it.label to it.value }
        assertEquals("Passed" to "1201", lines[0])
        assertEquals("Refused" to "3", lines[1])
        assertTrue(lines.contains("alarm-ringer" to "612 in · 0 refused"))
        assertTrue(lines.contains("● multi-device-sync" to "88 in · 2 refused"))
    }

    @Test
    fun `an empty network still gives the core row and the sheet copies as text`() {
        val empty = NetworkMap.build(emptyList(), emptyList(), { ResourceProfile() }, emptyMap())
        assertEquals(listOf("● core"), NetworkMap.rows(empty).map { it.title })
        assertEquals("0 passed · 0 refused", NetworkMap.rows(empty).first().metric)
        assertTrue(NetworkMap.text(NetworkMap.coreSheet(model())).contains("  alarm-ringer  612 in · 0 refused"))
    }

    @Test
    fun `a level is coloured green, orange or red`() {
        assertEquals(RowTone.OK, NetworkMap.toneOf(NetworkMap.Level.OK))
        assertEquals(RowTone.ATTENTION, NetworkMap.toneOf(NetworkMap.Level.ATTENTION))
        assertEquals(RowTone.PROBLEM, NetworkMap.toneOf(NetworkMap.Level.PROBLEM))
    }

    // ── Sockets (7.98.0) ──

    private fun socket(state: SocketState = SocketState.READY, failed: Long = 0, watched: Boolean = false) = SocketStats(
        "task-scheduling.quota.read", "task-scheduling", "quota", state, watched,
        listOf(LineStats("task-list-screen", "task-adapter.kt", 12_480, failed, 20.4, "Study: 600 s", "480 s left", if (failed > 0) "divided by zero (quota-rule.kt:12)" else "",
            if (watched) listOf(SeenQuestion(1, "first", "a"), SeenQuestion(2, "second", "b")) else emptyList())),
    )

    private fun withSockets(vararg sockets: SocketStats) = NetworkMap.build(levels, nodes, { profiles[it] ?: ResourceProfile() }, health, sockets.toList())

    @Test
    fun `a capability with only sockets has its router, and a socket is on its switch`() {
        val model = withSockets(socket())
        val row = NetworkMap.rows(model).first { it.service == "task-scheduling" }
        assertEquals("0 in · 0 refused · 0 waiting" to "1 switch · 0 nodes · 1 socket", row.metric to row.info)
        assertEquals("4 routers · 4 switches · 4 nodes · 1 socket", NetworkMap.rows(model).first().info)
        val sheet = NetworkMap.routerSheet(model.routers.first { it.service == "task-scheduling" })
        assertEquals(listOf("Switch quota · 0 in · 0 dropped"), sheet.filterIsInstance<Part.Label>().map { it.text })
        assertTrue(sheet.filterIsInstance<Part.Line>().any { it.label == "quota.read" && it.value == "socket · 12,480 asked · 0 failed" })
    }

    @Test
    fun `a socket with a problem marks its router, and the router says which and why`() {
        val closed = NetworkMap.rows(withSockets(socket(SocketState.MISSING)))[1]
        assertEquals("● storage", closed.title)   // quarantined and missing are both problems: by name
        val row = NetworkMap.rows(withSockets(socket(SocketState.MISSING))).first { it.service == "task-scheduling" }
        assertEquals(NetworkMap.Level.PROBLEM to "task-scheduling.quota.read: Nothing answers: the box was not started", row.level to row.note)
        assertEquals(NetworkMap.Level.ATTENTION, withSockets(socket(failed = 2)).routers.first { it.service == "task-scheduling" }.level)
    }

    @Test
    fun `a socket's row says how often it was asked and by whom`() {
        val row = NetworkMap.socketRows(listOf(socket())).single()
        assertEquals("12,480 asked · 0 failed · slowest 0.02 ms", row.metric)
        assertEquals("from task-list-screen 12,480", row.info)
        assertEquals(NetworkMap.Level.OK, row.level)
    }

    @Test
    fun `a socket with a problem says it, a closed one is red and first`() {
        assertEquals("Last problem: divided by zero (quota-rule.kt:12)", NetworkMap.socketRows(listOf(socket(failed = 3))).single().note)
        val rows = NetworkMap.socketRows(listOf(socket(), socket(SocketState.CLOSED, 5)))
        assertEquals(NetworkMap.Level.PROBLEM, rows.first().level)
        assertTrue(rows.first().note.startsWith("Closed"))
    }

    @Test
    fun `a watched socket shows its questions, the newest first`() {
        val lines = NetworkMap.socketSheet(socket(watched = true)) { "$it" }.filterIsInstance<Part.Line>().map { it.label }
        assertEquals(listOf("2  second", "1  first"), lines.takeLast(2))
    }
}
