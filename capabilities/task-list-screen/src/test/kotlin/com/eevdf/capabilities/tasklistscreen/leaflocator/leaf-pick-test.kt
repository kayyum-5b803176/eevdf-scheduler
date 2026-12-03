package com.eevdf.capabilities.tasklistscreen.leaflocator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Finding "the first leaf of a group" in a tab's outline, and which groups must be open for the group to show. */
class LeafPickTest {

    private fun group(id: String, depth: Int, link: Boolean = false) = OutlineRow(id, depth, isGroup = true, canSelect = false, isLinkRow = link)
    private fun leaf(id: String, depth: Int, canSelect: Boolean = true) = OutlineRow(id, depth, isGroup = false, canSelect = canSelect)

    @Test fun `the first leaf under the group is found`() {
        val rows = listOf(group("g", 0), leaf("a", 1), leaf("b", 1))
        assertEquals(1, LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `a leaf inside a child group counts, in the order the screen shows them`() {
        val rows = listOf(group("g", 0), group("sub", 1), leaf("deep", 2), leaf("b", 1))
        assertEquals(2, LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `an empty child group is passed over for the next leaf`() {
        val rows = listOf(group("g", 0), group("empty", 1), leaf("b", 1))
        assertEquals(2, LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `a leaf that cannot be selected is skipped`() {
        val rows = listOf(group("g", 0), leaf("done", 1, canSelect = false), leaf("ok", 1))
        assertEquals(2, LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `a group with nothing selectable under it has no leaf`() {
        val rows = listOf(group("g", 0), group("sub", 1), leaf("done", 2, canSelect = false))
        assertNull(LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `an empty group has no leaf`() {
        val rows = listOf(group("g", 0), leaf("next", 0))
        assertNull(LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `a leaf of the next sibling is not this group's leaf`() {
        val rows = listOf(group("g", 0), group("h", 0), leaf("belongsToH", 1))
        assertNull(LeafPick.firstLeafIndexUnder(rows, "g"))
        assertEquals(2, LeafPick.firstLeafIndexUnder(rows, "h"))
    }

    @Test fun `the search stops at the end of the group, not the end of the list`() {
        val rows = listOf(group("top", 0), group("g", 1), group("sibling", 1), leaf("x", 2))
        assertNull(LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `a group that is not on screen has no row to look under`() {
        assertNull(LeafPick.firstLeafIndexUnder(listOf(group("other", 0), leaf("a", 1)), "g"))
        assertNull(LeafPick.firstLeafIndexUnder(emptyList(), "g"))
    }

    @Test fun `a row of the group's own place is preferred over a link to it`() {
        val rows = listOf(group("g", 0, link = true), leaf("viaLink", 1), group("g", 0), leaf("real", 1))
        assertEquals(3, LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    @Test fun `a link row is used when it is the only row of the group`() {
        val rows = listOf(group("g", 0, link = true), leaf("viaLink", 1))
        assertEquals(1, LeafPick.firstLeafIndexUnder(rows, "g"))
    }

    // ── The row of a leaf itself ──────────────────────────────────────────────

    @Test fun `a leaf's own row is found`() {
        val rows = listOf(group("g", 0), leaf("a", 1), leaf("b", 1))
        assertEquals(2, LeafPick.rowIndexOfLeaf(rows, "b"))
    }

    @Test fun `a leaf with no row is not on screen`() {
        assertNull(LeafPick.rowIndexOfLeaf(listOf(group("g", 0), leaf("a", 1)), "zzz"))
        assertNull(LeafPick.rowIndexOfLeaf(emptyList(), "a"))
    }

    @Test fun `a group row is never taken for a leaf`() {
        assertNull(LeafPick.rowIndexOfLeaf(listOf(group("a", 0)), "a"))
    }

    @Test fun `a leaf's own place is preferred over a link to it`() {
        val linked = OutlineRow("x", 1, isGroup = false, canSelect = true, isLinkRow = true)
        val rows = listOf(linked, leaf("x", 1))
        assertEquals(1, LeafPick.rowIndexOfLeaf(rows, "x"))
        assertEquals(0, LeafPick.rowIndexOfLeaf(listOf(linked), "x"))
    }

    // ── What must be open ─────────────────────────────────────────────────────

    private val tree = mapOf("leaf" to "inner", "inner" to "outer", "outer" to null)

    @Test fun `a leaf needs every group above it, and nothing else`() {
        val open = LeafPick.groupsToOpen("leaf", targetIsGroup = false, parentOf = { tree[it] }, groupsBelow = emptyList())
        assertEquals(listOf("inner", "outer"), open)
    }

    @Test fun `a leaf at the top level needs nothing`() {
        assertEquals(emptyList<String>(), LeafPick.groupsToOpen("outer", false, { tree[it] }, emptyList()))
    }

    @Test fun `a group needs the groups above it, itself and the groups below it`() {
        val open = LeafPick.groupsToOpen("inner", targetIsGroup = true, parentOf = { tree[it] }, groupsBelow = listOf("sub1", "sub2"))
        assertEquals(listOf("outer", "inner", "sub1", "sub2"), open)
    }

    @Test fun `groups below a leaf are never listed`() {
        // a caller that passes groupsBelow for a leaf by mistake still gets only what a leaf needs
        val open = LeafPick.groupsToOpen("leaf", false, { tree[it] }, listOf("stray"))
        assertEquals(listOf("inner", "outer"), open)
    }

    // ── Inside a woken task ───────────────────────────────────────────────────

    private val family = mapOf("leaf" to "inner", "inner" to "outer", "outer" to null, "stranger" to null)

    @Test fun `a task is inside itself`() {
        assertEquals(true, LeafPick.isWithin("outer", "outer") { family[it] })
    }

    @Test fun `anything below a group is inside it, at any depth`() {
        assertEquals(true, LeafPick.isWithin("inner", "outer") { family[it] })
        assertEquals(true, LeafPick.isWithin("leaf", "outer") { family[it] })
    }

    @Test fun `a group is not inside what is below it`() {
        assertEquals(false, LeafPick.isWithin("outer", "leaf") { family[it] })
    }

    @Test fun `another family is not inside`() {
        assertEquals(false, LeafPick.isWithin("stranger", "outer") { family[it] })
    }

    @Test fun `nothing current is inside nothing`() {
        assertEquals(false, LeafPick.isWithin(null, "outer") { family[it] })
    }

    @Test fun `a parent loop ends the search`() {
        val loop = mapOf("a" to "b", "b" to "a")
        assertEquals(false, LeafPick.isWithin("a", "zzz") { loop[it] })
    }

    // ── Ancestors ─────────────────────────────────────────────────────────────

    private val parents = mapOf("c" to "b", "b" to "a", "a" to null)

    @Test fun `ancestors come nearest first`() {
        assertEquals(listOf("b", "a"), LeafPick.ancestorsOf("c") { parents[it] })
    }

    @Test fun `a top-level group has no ancestors`() {
        assertEquals(emptyList<String>(), LeafPick.ancestorsOf("a") { parents[it] })
    }

    @Test fun `an unknown group has no ancestors`() {
        assertEquals(emptyList<String>(), LeafPick.ancestorsOf("zzz") { parents[it] })
    }

    @Test fun `a parent loop ends the walk`() {
        val loop = mapOf("a" to "b", "b" to "c", "c" to "a")
        assertEquals(listOf("b", "c"), LeafPick.ancestorsOf("a") { loop[it] })
    }
}
