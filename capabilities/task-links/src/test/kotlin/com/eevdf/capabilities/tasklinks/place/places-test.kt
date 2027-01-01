package com.eevdf.capabilities.tasklinks

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {

    private val homes = listOf(TaskHome("study", null), TaskHome("evening", null), TaskHome("book", "study"))

    private fun shown(vararg links: Link) = Places.shown(homes, placesOf(homes, links.toList())).map { Triple(it.task, it.group, it.link) }

    @Test fun `without hardlinks each task is at its home`() =
        assertEquals(listOf(Triple("study", null, null), Triple("evening", null, null), Triple("book", "study", null)), shown())

    @Test fun `a hardlink is one place more, after the homes`() =
        assertEquals(listOf(Triple("book", "study", null), Triple("book", "evening", "h1")), shown(hardlink("h1", "book", "evening")).takeLast(2))

    @Test fun `a hardlink of a task that is not in the list shows nothing`() = assertEquals(shown(), shown(hardlink("h1", "gone", "evening")))

    @Test fun `an arrow is a place too, but it holds nothing`() =
        assertEquals(listOf(true, true, false), Places.shown(homes, placesOf(homes, listOf(hardlink("h", "book", "evening"), symlink("s", "book", "evening")))).filter { it.task == "book" }.map { it.holds && it.ownVrt })
}
