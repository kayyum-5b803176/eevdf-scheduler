package com.eevdf.capabilities.designsystem.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScreensTest {

    private fun ok(vararg lines: String) = Screens.parse(lines.joinToString("\n"))
    private fun problems(vararg lines: String) = Screens.problems(lines.joinToString("\n"))

    @Test fun `a plain screen reads into nodes`() {
        val s = ok(
            "screen: demo", "title: Demo",
            "body:",
            "  - section:", "      title: Group", "      items:",
            "        - toggle: { id: one, label: One, help: why }",
            "        - dropdown: { id: two, label: Two, options: [a, b] }",
            "        - nav: { label: Go, to: SomeActivity }",
            "  - divider",
            "  - note: Hello",
        )
        assertEquals("demo", s.id)
        assertEquals(3, s.body.size)
        val section = s.body[0]
        assertEquals("Group", section.text("title"))
        assertEquals(listOf("toggle", "dropdown", "nav"), section.items.map { it.type })
        assertEquals(listOf("a", "b"), section.items[1].list("options"))
        assertEquals("SomeActivity", section.items[2].text("to"))
        assertEquals("Hello", s.body[2].text("text"))
        assertEquals(6, s.allNodes().size)
    }

    @Test fun `tabs hold their own items`() {
        val s = ok("screen: t", "title: T", "tabs:", "  - label: first", "    items:", "      - note: a",
            "  - label: second", "    items:", "      - note: b")
        assertEquals(listOf("first", "second"), s.tabs.map { it.label })
        assertEquals("b", s.tabs[1].items[0].text("text"))
    }

    @Test fun `a panel takes a chart height from a short list and a calendar is a component`() {
        val s = ok("screen: t", "title: T", "body:", "  - panel: { id: a, label: A, chart: tall }", "  - calendar: { id: c, label: C }")
        assertEquals("tall", s.body[0].text("chart"))
        assertEquals("c", s.body[1].id)
        val bad = problems("screen: t", "title: T", "body:", "  - panel: { id: a, label: A, chart: 280 }")
        assertTrue(bad.toString(), bad.any { it.contains("chart") && it.contains("standard") })
    }

    @Test fun `shorthand fills the named field`() {
        val s = ok("screen: t", "title: T", "body:", "  - nav: Plain row", "  - custom: slot-one")
        assertTrue(problems("screen: t", "title: T", "body:", "  - section: Heading").any { it.contains("items") })
        assertEquals("Plain row", s.body[0].text("label"))
        assertEquals("slot-one", s.body[1].id)
    }

    @Test fun `a bar holds buttons only and a menu may have an entry`() {
        val s = ok("screen: t", "title: T", "body:", "  - menu: { id: m, label: M, entry: Name }",
            "bar:", "  - button: { id: cancel, label: Cancel }", "  - button: { id: save, label: Save }")
        assertEquals(listOf("cancel", "save"), s.bar.map { it.id })
        assertEquals("Name", s.body[0].text("entry"))
        assertTrue(problems("screen: t", "title: T", "body:", "  - note: hi", "bar:", "  - toggle: { id: a, label: A }").any { it.contains("bar") })
        assertTrue(problems("screen: t", "title: T", "body:", "  - menu: { id: m }").any { it.contains("label") })
        assertTrue(problems("screen: t", "title: T", "body:", "  - note: hi", "bar:", "  - button: { id: a, label: A }", "  - button: { id: a, label: B }").any { it.contains("duplicate") || it.contains("twice") || it.contains("already") })
    }

    @Test fun `number and duration may sit inside an earlier toggle, and are checked`() {
        val s = ok("screen: t", "title: T", "body:",
            "  - toggle: { id: share, label: Share }",
            "  - number: { id: pct, label: Pinned, unit: \"%\", min: 0, max: 100, of: share }",
            "  - duration: { id: slice, label: Slice }")
        assertEquals("share", s.body[1].text("of"))
        assertEquals("%", s.body[1].text("unit"))
        assertEquals(null, s.body[2].text("of"))
        // The toggle must come first, and be a toggle.
        assertTrue(problems("screen: t", "title: T", "body:", "  - number: { id: pct, label: P, of: share }", "  - toggle: { id: share, label: S }")
            .any { it.contains("body[0].number.of") && it.contains("earlier") })
        assertTrue(problems("screen: t", "title: T", "body:", "  - duration: { id: a, label: A }", "  - duration: { id: b, label: B, of: a }")
            .any { it.contains("body[1].duration.of") })
        // A range must be whole numbers, low to high, and a field inside a toggle's card has no help of its own.
        val bad = problems("screen: t", "title: T", "body:", "  - toggle: { id: s, label: S }", "  - number: { id: n, label: N, min: 5, max: 2, of: s, help: why }")
        assertTrue(bad.any { it.contains("max: must be above min") })
        assertTrue(bad.any { it.contains("help") && it.contains("another card") })
        assertTrue(problems("screen: t", "title: T", "body:", "  - number: { id: n, label: N, min: x }").any { it.contains("min: must be a whole number") })
    }

    @Test fun `fields of every kind may sit inside an earlier menu or toggle`() {
        val s = ok("screen: t", "title: T", "body:",
            "  - menu: { id: task, label: Task, entry: Name }",
            "  - text: { id: note, label: Note, of: task }",
            "  - text: { id: share, label: Share, keys: number, of: task }",
            "  - pick: { id: parent, label: Parent, of: task }",
            "  - select: { id: kind, label: Kind, options: [A, B], of: task }",
            "  - scale: { id: prio, label: Priority, min: 1, max: 99, step: 1, of: task }",
            "  - chips: { id: days, options: [Mon, Tue], of: task }",
            "  - toggle: { id: on, label: On }",
            "  - number: { id: n, label: N, of: on }")
        assertEquals(listOf("menu", "text", "text", "pick", "select", "scale", "chips", "toggle", "number"), s.body.map { it.type })
        assertEquals("number", s.body[2].text("keys"))
        assertEquals(listOf("A", "B"), s.body[4].list("options"))
    }

    @Test fun `a field with of must name an earlier toggle or menu, and the new fields need it`() {
        // 'of' is required on the field components that only live inside a card.
        for (c in listOf("text: { id: a, label: A }", "pick: { id: a, label: A }", "select: { id: a, label: A, options: [X] }",
            "scale: { id: a, label: A, min: 1, max: 5, step: 1 }", "chips: { id: a, options: [X] }")) {
            assertTrue(c, problems("screen: t", "title: T", "body:", "  - $c").any { it.contains(".of: required") })
        }
        // A section, a dropdown or another field is not a card to put a field in.
        assertTrue(problems("screen: t", "title: T", "body:", "  - text: { id: a, label: A, of: nope }")
            .any { it.contains("toggle or menu written earlier") })
        assertTrue(problems("screen: t", "title: T", "body:", "  - text: { id: a, label: A, of: b }", "  - menu: { id: b, label: B }")
            .any { it.contains("body[0].text.of") })
        // Checks of the new components.
        assertTrue(problems("screen: t", "title: T", "body:", "  - menu: { id: m, label: M }", "  - scale: { id: s, label: S, min: 5, max: 2, step: 1, of: m }")
            .any { it.contains("max: must be above min") })
        assertTrue(problems("screen: t", "title: T", "body:", "  - menu: { id: m, label: M }", "  - text: { id: s, label: S, keys: emoji, of: m }")
            .any { it.contains("keys: must be text or number") })
        // A field inside a card has no explanation of its own: it is not a known field there.
        assertTrue(problems("screen: t", "title: T", "body:", "  - menu: { id: m, label: M }", "  - pick: { id: s, label: S, of: m, help: why }")
            .any { it.contains("help") })
    }

    @Test fun `unknown components and fields are named with where`() {
        val p = problems("screen: t", "title: T", "body:", "  - knob: { id: x }", "  - toggle: { id: a, label: A, colour: red }")
        assertTrue(p.any { it.startsWith("body[0]") && it.contains("unknown component 'knob'") })
        assertTrue(p.any { it.startsWith("body[1].toggle.colour") && it.contains("how it looks") })
    }

    @Test fun `a slider needs a number range`() {
        val good = ok("screen: t", "title: T", "body:", "  - slider: { id: v, label: V, min: 0, max: 100, step: 5 }")
        assertEquals("100", good.body[0].text("max"))
        val bad = problems("screen: t", "title: T", "body:", "  - slider: { id: v, label: V, min: 10, max: 5, step: 0 }")
        assertTrue(bad.any { it.contains("max: must be above min") })
        assertTrue(bad.any { it.contains("step: must be a number above 0") })
        assertTrue(problems("screen: t", "title: T", "body:", "  - slider: { id: v, label: V, min: a, max: 5, step: 1 }").any { it.contains("min: must be a number") })
    }

    @Test fun `looks are refused with a reason`() {
        for (look in listOf("color", "width", "padding", "textSize", "style", "bold")) {
            val p = problems("screen: t", "title: T", "body:", "  - toggle: { id: a, label: A, $look: 1 }")
            assertTrue("$look -> $p", p.any { it.contains("not how it looks") })
        }
    }

    @Test fun `required fields and types are checked`() {
        val p = problems(
            "screen: t", "title: T", "body:",
            "  - toggle: { id: a }",
            "  - dropdown: { id: b, label: B, options: [] }",
            "  - nav: { label: [x] }",
        )
        assertTrue(p.any { it.contains("body[0].toggle.label") && it.contains("required") })
        assertTrue(p.any { it.contains("body[1].dropdown.options") && it.contains("required") })
        assertTrue(p.any { it.contains("body[2].nav.label") && it.contains("must be text") })
    }

    @Test fun `choice needs an id, a label and options`() {
        assertTrue(problems("screen: t", "title: T", "body:", "  - choice: { id: c, label: C, options: [a, b], help: why }").isEmpty())
        val p = problems("screen: t", "title: T", "body:", "  - choice: { label: C }")
        assertTrue(p.any { it.contains("choice.id") }); assertTrue(p.any { it.contains("choice.options") })
    }

    @Test fun `ids are unique and well formed`() {
        val p = problems("screen: t", "title: T", "body:", "  - toggle: { id: a, label: A }", "  - toggle: { id: a, label: B }", "  - toggle: { id: Bad_Id, label: C }")
        assertTrue(p.any { it.contains("used twice") })
        assertTrue(p.any { it.contains("not a valid id") })
    }

    @Test fun `showIf must name a toggle of the same screen`() {
        assertTrue(problems("screen: t", "title: T", "body:", "  - toggle: { id: a, label: A }", "  - note: { text: x, showIf: a }").isEmpty())
        assertTrue(problems("screen: t", "title: T", "body:", "  - toggle: { id: a, label: A }", "  - note: { text: x, showIf: \"!a\" }").isEmpty())
        val p = problems("screen: t", "title: T", "body:", "  - note: { text: x, showIf: nothing }")
        assertTrue(p.any { it.contains("'nothing' is not a toggle") })
    }

    @Test fun `tabs and body are exclusive and sections do not nest`() {
        assertTrue(problems("screen: t", "title: T").any { it.contains("either 'tabs' or 'body'") })
        assertTrue(problems("screen: t", "title: T", "body: []", "tabs: []").any { it.contains("either 'tabs' or 'body'") })
        val p = problems("screen: t", "title: T", "body:", "  - section:", "      title: A", "      items:",
            "        - section:", "            title: B", "            items:", "              - divider")
        assertTrue(p.any { it.contains("cannot hold another section") })
    }

    @Test fun `all problems are reported at once and a bad yaml is one problem`() {
        val e = try { Screens.parse("screen: t\ntitle: T\nbody:\n  - nope\n  - toggle: {}"); null } catch (x: ScreenException) { x }
        assertTrue(e!!.problems.size >= 3)
        assertEquals(1, problems("a: [1,").size)
    }

    @Test fun `every component in the catalog has a unique name and valid fields`() {
        val types = Catalog.components.map { it.type }
        assertEquals(types.size, types.toSet().size)
        for (c in Catalog.components) {
            assertEquals(c.type, c.fields.size, c.fields.map { it.name }.toSet().size)
            c.shorthand?.let { assertTrue("${c.type}: shorthand names a field", c.field(it) != null) }
            if (c.container) assertTrue(c.field("items") == null)
        }
    }

    /** The guard: every screen file in the repository is valid. A new .screen.yaml is covered with no change here. */
    @Test fun `every screen file in the repository is valid`() {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        if (dir == null) return   // not run from inside the project; nothing to check
        val files = File(dir, "capabilities").walkTopDown()
            .filter { it.isFile && it.name.endsWith(".screen.yaml") && "/build/" !in it.path }.toList()
        val seen = HashMap<String, File>()
        val all = ArrayList<String>()
        for (f in files) {
            val text = f.readText()
            Screens.problems(text).forEach { all += "${f.name}: $it" }
            val id = (Yaml.parse(text) as? Map<*, *>)?.get("screen") as? String
            if (id != null) {
                if (!f.name.equals("$id.screen.yaml")) all += "${f.name}: the file name must be '$id.screen.yaml'"
                seen.put(id, f)?.let { all += "${f.name}: the screen name '$id' is also used by ${it.path}" }
            }
        }
        assertTrue(all.joinToString("\n"), all.isEmpty())
    }
}
