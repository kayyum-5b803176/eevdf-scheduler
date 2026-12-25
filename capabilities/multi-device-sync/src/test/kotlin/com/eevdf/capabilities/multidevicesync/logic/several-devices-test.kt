package com.eevdf.capabilities.multidevicesync.logic

import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 7.75.0: more than two devices. */
class SeveralDevicesTest {

    private var time = 1_700_000_000_000L
    private val root = Files.createTempDirectory("several").toFile()

    private inner class Device(val name: String, extra: List<String> = emptyList()) {
        val folder = File(root, name).apply { mkdirs() }
        val db = JdbcSyncDb(File(root, "$name.db").path).apply { exec("CREATE TABLE tasks(id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)"); extra.forEach { exec(it) } }
        val engine = SyncEngine(db, name.lowercase(), { time }).also { it.init() }
        val session = SyncSession(engine, SyncFolder(folder, name.lowercase()), { time }, "test", name)
        fun join() { time += 2_000; engine.bootstrap(); session.cycle(SyncSession.JoinChoice.KEEP_MINE) }
        fun sync(after: Long = 2_000) { time += after; session.cycle() }
        fun add(id: String, text: String = "from $name") = db.exec("INSERT OR REPLACE INTO tasks VALUES(?, ?)", listOf(id, text))
        fun tasks() = db.queryRows("SELECT id FROM tasks ORDER BY id").joinToString("") { it["id"].toString() }
        fun journal() = SyncFolder(folder, "radio").inventory().filter { it.kind == 'j' }.map { it.name }.sorted()
    }

    private fun meet(a: Device, b: Device) {
        time += 1_000
        val aOut = PipedOutputStream(); val bIn = PipedInputStream(aOut, 1 shl 16)
        val bOut = PipedOutputStream(); val aIn = PipedInputStream(bOut, 1 shl 16)
        var error: Throwable? = null
        val t = Thread { try { DeviceExchange(SyncFolder(b.folder, "radio"), b.name, { time }).run(false, bIn, bOut) } catch (e: Throwable) { error = e } }
        t.start()
        DeviceExchange(SyncFolder(a.folder, "radio"), a.name, { time }).run(true, aIn, aOut)
        t.join(30_000); error?.let { throw it }
        a.sync(); b.sync()
    }

    @Test fun `two devices that never meet get each other's changes through a third`() {
        val x = Device("X"); val y = Device("Y"); val z = Device("Z")
        x.add("1"); for (d in listOf(x, y, z)) d.join()
        meet(x, y); meet(y, z); meet(x, y)
        z.add("3"); z.sync(); meet(y, z); meet(x, y)
        x.add("4"); x.sync(); meet(x, y); meet(y, z)
        assertEquals(listOf("134", "134", "134"), listOf(x, y, z).map { it.tasks() })
    }

    @Test fun `files the home phone cleaned up go everywhere, also on a device that never meets it, and only after they were read`() {
        val random = java.util.Random(3)
        val x = Device("X"); val y = Device("Y"); val z = Device("Z")
        for (d in listOf(x, y, z)) d.join()
        repeat(3) { meet(x, y); meet(y, z) }
        repeat(120) { n ->
            repeat(4) { x.add("%02d".format((n * 4 + it) % 40), CharArray(12_000) { ' ' + 1 + random.nextInt(90) }.concatToString()) }
            x.sync(3 * 3_600_000L)
            if (random.nextBoolean()) meet(x, y)
            if (random.nextInt(3) == 0) meet(y, z)
        }
        time += 86_400_000L
        repeat(4) { meet(x, y); meet(y, z) }
        fun ofX(d: Device) = d.journal().filter { it.startsWith("j-x-") }
        assertTrue("nothing was cleaned up, so this proves nothing", ofX(x).size < 10)
        assertEquals(ofX(x), ofX(y)); assertEquals(ofX(x), ofX(z))
        assertEquals(x.db.queryRows("SELECT * FROM tasks ORDER BY id"), z.db.queryRows("SELECT * FROM tasks ORDER BY id"))
    }

    @Test fun `random meetings of four devices over weeks lose nothing and bring back nothing that was cleaned up`() {
        val random = java.util.Random(5)
        val all = listOf("X", "Y", "Z", "W").map { Device(it) }
        all.forEach { it.join() }; repeat(3) { for (a in all) for (b in all) if (a !== b) meet(a, b) }
        val last = sortedMapOf<String, String>()   // what was written last, wherever that was
        repeat(160) { n ->
            val d = all[random.nextInt(4)]
            // Text that does not compress, so the journals fill many files.
            repeat(4) { val id = "%02d".format((n * 4 + it) % 40); last[id] = CharArray(12_000) { ' ' + 1 + random.nextInt(90) }.concatToString(); d.add(id, last[id]!!) }
            d.sync(6 * 3_600_000L)
            val a = all[random.nextInt(4)]; val b = all[random.nextInt(4)]; if (a !== b) meet(a, b)
        }
        time += 86_400_000L
        repeat(4) { for (a in all) for (b in all) if (a !== b) meet(a, b) }
        for (d in all) assertTrue("${d.name} lost something", last == d.db.queryRows("SELECT id, name FROM tasks").associate { it["id"].toString() to it["name"].toString() })
        val cleaned = all.count { d -> d.journal().filter { it.startsWith("j-${d.name.lowercase()}-") }.minOf { SyncFolder(d.folder, "radio").segmentOf(it)!! } > 1 }
        assertTrue("nothing was cleaned up, so this proves nothing", cleaned >= 3)
        // Everyone read everything: the copies are the originals that are left, no more.
        for (d in all) for (other in all) {
            val own = d.journal().filter { SyncFolder(d.folder, "radio").memberOf('j', it) == d.name.lowercase() }
            assertEquals("${d.name} on ${other.name}", own, other.journal().filter { SyncFolder(d.folder, "radio").memberOf('j', it) == d.name.lowercase() })
        }
    }

    @Test fun `with tasks switched off nothing of them goes out or comes in, settings do, and switching on again merges by real time`() {
        val settings = listOf("CREATE TABLE shared_setting(k TEXT NOT NULL PRIMARY KEY, v TEXT)")
        val x = Device("X", settings); val y = Device("Y", settings); val ey = y.engine
        fun both() { x.sync(); y.sync(); meet(x, y); meet(x, y) }
        fun name(d: Device, id: String) = d.db.queryString("SELECT name FROM tasks WHERE id = ?", listOf(id))
        x.add("1", "one"); x.add("2", "two"); x.add("4", "four"); x.join(); y.join(); both()
        assertEquals("124", y.tasks())

        // Changes are stamped with the real clock, so real time passes between them.
        ey.tasksPaused = true
        y.add("1", "older, by Y"); Thread.sleep(5); x.add("1", "newer, by X")
        x.add("2", "older, by X"); Thread.sleep(5); y.add("2", "newer, by Y"); x.add("3", "new"); x.db.exec("DELETE FROM tasks WHERE id = '4'")
        y.db.exec("INSERT INTO shared_setting VALUES('set|theme', 'dark')")
        both(); both()
        assertEquals("dark", x.db.queryString("SELECT v FROM shared_setting", emptyList()))
        assertEquals("older, by X", name(x, "2")); assertEquals("older, by Y", name(y, "1")); assertEquals("124", y.tasks())
        assertFalse(ey.hasPendingLocalChanges())

        time += 1_000; ey.resumeTasks(); both(); both()
        for (d in listOf(x, y)) { assertEquals("newer, by X", name(d, "1")); assertEquals("newer, by Y", name(d, "2")); assertEquals("123", d.tasks()) }
    }

    @Test fun `the links of any number of devices never form a ring, and a device that waits gets its turn`() {
        val random = java.util.Random(9)
        repeat(200) {
            var now = 0L
            val n = 3 + random.nextInt(8)
            val open = HashSet<Pair<Int, Int>>()
            val tables = (0 until n).map { me ->
                LinkTable<Pair<Int, Int>>(60_000, { now }, { it in open }, { open -= it })
            }
            repeat(300) {
                now += random.nextInt(20_000)
                val a = random.nextInt(n); val b = random.nextInt(n)
                if (a == b) return@repeat
                val link = minOf(a, b) to maxOf(a, b)
                if (link in open) { if (random.nextInt(3) == 0) open -= link; return@repeat }
                open += link
                val kept = listOf(a to b, b to a).map { (me, other) -> tables[me].add(link, "d$me", "d$other", "addr$other", "d$a") }
                if (false in kept) open -= link
                // No ring: every group of linked devices has one link fewer than devices.
                val group = IntArray(n) { it }
                fun top(i: Int): Int = if (group[i] == i) i else top(group[i])
                for ((p, q) in open) { assertTrue("ring in $open", top(p) != top(q)); group[top(p)] = top(q) }
            }
        }
        var now = 0L; val open = hashSetOf("y", "x")
        val z = LinkTable<String>(60_000, { now }, { it in open }, { open -= it })
        assertTrue(z.add("y", "dz", "dy", "Y", "dy"))
        assertFalse(z.add("x", "dz", "dx", "X", "dx"))
        now = 61_000
        assertTrue(z.add("x", "dz", "dx", "X", "dx")); assertEquals(listOf("x"), z.open())
        // Both dialled at the same moment: one survives. The same device dialling later has lost the old link.
        open += "x2"; assertFalse(z.add("x2", "dz", "dx", "X", "dz"))
        now += 11_000; assertTrue(z.add("x2", "dz", "dx", "X", "dz")); assertEquals(listOf("x2"), z.open())
    }

    @Test fun `the device chosen before is kept, and an older version still finds it`() {
        val dir = File(root, "old").apply { mkdirs() }
        File(dir, "eevdf-sync").mkdirs()
        val file = File(dir, "eevdf-sync/device.json")
        file.writeText("""{"id":"abcdef123456","bt":true,"peerAddress":"AA:BB","peerName":"Pad","peerDevice":"xyz123","bg":true}""")
        val folder = SyncFolder(dir, "radio")
        val s = folder.deviceSettings()
        assertEquals(listOf(SyncFolder.PeerDevice("AA:BB", "Pad", "xyz123")), s.peers)
        folder.saveDeviceSettings(s.copy(peers = s.peers + SyncFolder.PeerDevice("CC:DD", "Phone 3")))
        assertEquals(2, folder.deviceSettings().peers.size); assertTrue(folder.deviceSettings().keepAlive)
        assertTrue(file.readText().contains("\"peerAddress\":\"AA:BB\""))
    }
}
