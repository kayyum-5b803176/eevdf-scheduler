package com.eevdf.capabilities.multidevicesync.logic

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsMergeTest {

    /** A device; [table] stands for the shared table after a sync. */
    private class Device(val name: String, vararg start: Pair<String, String>) {
        val here = hashMapOf(*start); val agreed = HashMap<String, String>(); val changed = HashMap<String, Long>(); var since = 0L
        val rows = HashMap<String, SettingsMerge.Row>()
        var chosen = true
        fun set(id: String, value: String, at: Long) { if (value.isEmpty()) here.remove(id) else here[id] = value; changed[id] = at }
        fun step(now: Long) {
            val p = SettingsMerge.plan(here, agreed, SettingsMerge.shared(rows.values.toList()), changed, since == 0L, now) { chosen }
            for ((id, s) in p.share) rows["set|$id"] = SettingsMerge.Row(id, s, null, 0)
            for ((id, v) in p.offer) rows["offer|$now|$name|$id"] = SettingsMerge.Row(id, SettingsMerge.Shared(v, now), name, now)
            for ((id, v) in p.use) if (v.isEmpty()) here.remove(id) else here[id] = v
            agreed += p.agreed + p.use; if (since == 0L) since = now
        }
    }

    /** The engine keeps the newer row; both sides then compare. */
    private fun sync(a: Device, b: Device, now: Long) {
        for ((from, to) in listOf(a to b, b to a)) for ((k, r) in from.rows) { val old = to.rows[k]; if (old == null || r.value.at > old.value.at) to.rows[k] = r }
        a.step(now); b.step(now)
        for ((from, to) in listOf(a to b, b to a)) for ((k, r) in from.rows) { val old = to.rows[k]; if (old == null || r.value.at > old.value.at) to.rows[k] = r }
        a.step(now); b.step(now)
    }

    @Test fun `the first device gives its settings, also when the second one started before they met`() {
        val a = Device("a", "theme" to "dark", "volume" to "5"); val b = Device("b", "theme" to "light", "slot" to "B")
        a.step(100); b.step(200); sync(a, b, 300)
        assertEquals(mapOf("theme" to "dark", "volume" to "5", "slot" to "B"), a.here.toSortedMap().toMap().let { linkedMapOf("theme" to it["theme"], "volume" to it["volume"], "slot" to it["slot"]) })
        assertEquals(a.here, b.here)
    }

    @Test fun `a later change wins over an offer and over an older change, wherever it was made`() {
        val a = Device("a", "theme" to "dark"); val b = Device("b"); a.step(1); b.step(2); sync(a, b, 3)
        b.set("theme", "light", 10); b.step(10); sync(a, b, 11); assertEquals("light", a.here["theme"])
        a.set("theme", "blue", 20); b.set("theme", "red", 21); a.step(22); b.step(22); sync(a, b, 23)
        assertEquals("red", a.here["theme"]); assertEquals("red", b.here["theme"])
        a.set("theme", "", 30); a.step(30); sync(a, b, 31); assertEquals(null, b.here["theme"])
    }

    @Test fun `while it is switched off nothing goes out or comes in, and afterwards the newer change wins`() {
        val a = Device("a", "x" to "0", "y" to "0"); val b = Device("b"); a.step(1); b.step(2); sync(a, b, 3)
        b.chosen = false
        b.set("x", "old-b", 10); a.set("x", "new-a", 12); a.set("y", "old-a", 13); b.set("y", "new-b", 15)
        a.step(16); b.step(16); sync(a, b, 17)
        assertEquals("new-a", a.here["x"]); assertEquals("old-b", b.here["x"]); assertEquals("old-a", a.here["y"])
        b.chosen = true; b.step(20); sync(a, b, 21)
        for (d in listOf(a, b)) { assertEquals("new-a", d.here["x"]); assertEquals("new-b", d.here["y"]) }
    }

    @Test fun `switching settings on for the first time later never overrules the others`() {
        val a = Device("a", "x" to "a"); val b = Device("b", "x" to "b", "z" to "only-b"); b.chosen = false
        a.step(1); b.step(2); a.set("x", "a2", 5); a.step(5); sync(a, b, 6); assertEquals("b", b.here["x"])
        b.chosen = true; b.step(10); sync(a, b, 11)
        for (d in listOf(a, b)) { assertEquals("a2", d.here["x"]); assertEquals("only-b", d.here["z"]) }
    }

    @Test fun `random changes on four devices end the same everywhere, with the last change of each setting`() {
        val random = java.util.Random(4)
        repeat(40) {
            val all = (0..3).map { i -> Device("d$i", *(0..5).filter { random.nextBoolean() }.map { "k$it" to "start$i" }.toTypedArray()) }
            var now = 0L; all.forEach { now += 10; it.step(now) }
            val last = HashMap<String, String>()
            repeat(120) { n ->
                now += 10; val d = all[random.nextInt(4)]
                if (random.nextInt(3) > 0) { val k = "k${random.nextInt(6)}"; d.set(k, "v$n", now); last[k] = "v$n"; if (random.nextBoolean()) d.step(now) }
                else { val e = all[random.nextInt(4)]; if (e !== d) sync(d, e, now) }
            }
            all.forEach { it.step(++now) }; repeat(3) { for (a in all) for (b in all) if (a !== b) sync(a, b, ++now) }
            for (d in all) { assertEquals(all[0].here, d.here); for ((k, v) in last) assertEquals(v, d.here[k]) }
        }
    }

    @Test fun `a value keeps its type`() {
        for (v in listOf<Any>(true, 7, 7L, 0.35f, "a:b|c", "", setOf("x", "y"))) assertEquals(v, SettingText.read(SettingText.write(v)))
        assertEquals(null, SettingText.read(""))
    }
}
