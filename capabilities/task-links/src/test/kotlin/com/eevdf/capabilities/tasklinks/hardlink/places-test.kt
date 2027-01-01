package com.eevdf.capabilities.tasklinks

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {

    private val homes = listOf(TaskPlace("study", null), TaskPlace("evening", null), TaskPlace("book", "study"))

    private fun shown(vararg links: Hardlink) = Places.shown(homes, links.toList()).map { Triple(it.task, it.group, it.hardlink) }

    @Test fun `without hardlinks each task is at its home`() =
        assertEquals(listOf(Triple("study", null, null), Triple("evening", null, null), Triple("book", "study", null)), shown())

    @Test fun `a hardlink is one place more, after the homes`() =
        assertEquals(listOf(Triple("book", "study", null), Triple("book", "evening", "h1")), shown(Hardlink("h1", "book", "evening")).takeLast(2))

    @Test fun `a hardlink of a task that is not in the list shows nothing`() = assertEquals(shown(), shown(Hardlink("h1", "gone", "evening")))
}
