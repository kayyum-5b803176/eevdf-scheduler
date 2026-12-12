package com.eevdf.capabilities.designsystem.screens

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogDocsTest {
    /** The manual lists every component, so a new one cannot be added without being documented. */
    @Test fun `docs manual SCREENS md has a section for every catalog component`() {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        if (dir == null) return
        val manual = File(dir, "docs/manual/SCREENS.md").readText()
        val missing = Catalog.components.filter { "### ${it.type}" !in manual }.map { it.type }
        assertTrue("SCREENS.md has no '### …' section for: $missing", missing.isEmpty())
    }
}
