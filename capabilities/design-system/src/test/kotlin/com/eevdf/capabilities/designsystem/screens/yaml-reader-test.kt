package com.eevdf.capabilities.designsystem.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class YamlReaderTest {

    private fun parse(vararg lines: String) = Yaml.parse(lines.joinToString("\n"))

    @Test fun `a mapping with scalars of each type`() {
        val v = parse("a: hello", "b: 12", "c: -3", "d: 1.5", "e: true", "f: false", "g: null", "h: ~") as Map<*, *>
        assertEquals("hello", v["a"]); assertEquals(12L, v["b"]); assertEquals(-3L, v["c"]); assertEquals(1.5, v["d"])
        assertEquals(true, v["e"]); assertEquals(false, v["f"]); assertNull(v["g"]); assertNull(v["h"])
    }

    @Test fun `quoted text keeps colons, hashes and escapes`() {
        val v = parse("a: \"x: y # not a comment\"", "b: 'it''s'", "c: \"tab\\there\\nnext\"") as Map<*, *>
        assertEquals("x: y # not a comment", v["a"])
        assertEquals("it's", v["b"])
        assertEquals("tab\there\nnext", v["c"])
    }

    @Test fun `comments are dropped but an apostrophe inside plain text is not a quote`() {
        val v = parse("# top", "a: don't stop # trailing", "b: 5   # five") as Map<*, *>
        assertEquals("don't stop", v["a"])
        assertEquals(5L, v["b"])
    }

    @Test fun `nested mappings and lists`() {
        val v = parse(
            "screen: demo",
            "body:",
            "  - toggle:",
            "      id: one",
            "      label: One",
            "  - divider",
            "  - note: hello there",
        ) as Map<*, *>
        val body = v["body"] as List<*>
        assertEquals(3, body.size)
        assertEquals(mapOf("toggle" to mapOf("id" to "one", "label" to "One")), body[0])
        assertEquals("divider", body[1])
        assertEquals(mapOf("note" to "hello there"), body[2])
    }

    @Test fun `a list at the same indent as its key`() {
        val v = parse("items:", "- a", "- b", "other: 1") as Map<*, *>
        assertEquals(listOf("a", "b"), v["items"])
        assertEquals(1L, v["other"])
    }

    @Test fun `an entry that starts on the dash line continues on the next lines`() {
        val v = parse("list:", "  - id: x", "    label: X", "  - id: y", "    label: Y") as Map<*, *>
        assertEquals(
            listOf(mapOf("id" to "x", "label" to "X"), mapOf("id" to "y", "label" to "Y")),
            v["list"],
        )
    }

    @Test fun `inline maps and lists`() {
        val v = parse("a: { id: x, options: [one, two, \"three, four\"], n: 3 }", "b: [1, 2]", "c: {}") as Map<*, *>
        assertEquals(mapOf("id" to "x", "options" to listOf("one", "two", "three, four"), "n" to 3L), v["a"])
        assertEquals(listOf(1L, 2L), v["b"])
        assertEquals(emptyMap<String, Any?>(), v["c"])
    }

    @Test fun `literal block text keeps line breaks and blank lines`() {
        val v = parse("help: |-", "  first line", "", "  second line", "next: 1") as Map<*, *>
        assertEquals("first line\n\nsecond line", v["help"])
        assertEquals(1L, v["next"])
    }

    @Test fun `folded block text joins lines`() {
        val v = parse("help: >-", "  one", "  two", "", "  three", "after: x") as Map<*, *>
        assertEquals("one two\nthree", v["help"])
        val clip = parse("t: >", "  a", "  b") as Map<*, *>
        assertEquals("a b\n", clip["t"])
    }

    @Test fun `block text inside a list entry`() {
        val v = parse("- toggle:", "    help: |-", "      line one", "      line two", "    id: a") as List<*>
        val toggle = (v[0] as Map<*, *>)["toggle"] as Map<*, *>
        assertEquals("line one\nline two", toggle["help"])
        assertEquals("a", toggle["id"])
    }

    @Test fun `an empty value is null`() {
        val v = parse("a:", "b: 1") as Map<*, *>
        assertNull(v["a"]); assertEquals(1L, v["b"])
    }

    @Test fun `mistakes say which line`() {
        fun lineOf(vararg lines: String): Int = try { parse(*lines); -1 } catch (e: YamlException) { e.line }
        assertEquals(2, lineOf("a: 1", "a: 2"))                    // duplicate key
        assertEquals(2, lineOf("a: 1", "\tb: 2"))                  // tab
        assertEquals(1, lineOf("a: \"never closed"))
        assertEquals(1, lineOf("a: { x: 1"))
        assertEquals(3, lineOf("a:", "  b: 1", "    c: 2"))        // over-indented
        assertEquals(2, lineOf("a: 1", "just text"))
    }

    @Test fun `windows line endings are fine`() {
        val v = Yaml.parse("a: 1\r\nb: two\r\n") as Map<*, *>
        assertEquals(1L, v["a"]); assertEquals("two", v["b"])
    }

    @Test fun `an empty file is null`() {
        assertNull(Yaml.parse(""))
        assertNull(Yaml.parse("# only a comment\n\n"))
    }

    @Test fun `anything unreadable throws YamlException and nothing else`() {
        for (bad in listOf("a: [1, 2", "a: 'x", "- - -", "a: b: c", "{", "key", "a:\n  - b\n c: d")) {
            try { Yaml.parse(bad); } catch (e: YamlException) { assertTrue(e.line >= 1) } catch (e: Exception) { fail("$bad -> $e") }
        }
    }
}
