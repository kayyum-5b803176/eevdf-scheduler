package com.eevdf.capabilities.shutdown

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShutdownSwitchTest {
    private val dir = File.createTempFile("shutdown", "").apply { delete(); mkdirs() }

    @After fun clean() { dir.deleteRecursively() }

    @Test fun `down stays down for the next process, and up again leaves nothing`() {
        assertFalse(ShutdownSwitch(dir).isDown())
        assertNull(ShutdownSwitch(dir).sinceMs())
        assertTrue(ShutdownSwitch(dir).down(1_700_000_000_000L))
        assertTrue(ShutdownSwitch(dir).isDown())
        assertEquals(1_700_000_000_000L, ShutdownSwitch(dir).sinceMs())
        assertTrue(ShutdownSwitch(dir).up())
        assertFalse(ShutdownSwitch(dir).isDown())
        assertTrue(ShutdownSwitch(dir).up())
    }

    @Test fun `a file that cannot be read still means down`() {
        ShutdownSwitch(dir).down(1L)
        File(dir, "no_backup/shutdown").writeText("?")
        assertTrue(ShutdownSwitch(dir).isDown())
        assertNull(ShutdownSwitch(dir).sinceMs())
    }

    @Test fun `when it cannot be saved the app is not shut down`() {
        File(dir, "no_backup").writeText("a file where the folder should be")
        assertFalse(ShutdownSwitch(dir).down(1L))
        assertFalse(ShutdownSwitch(dir).isDown())
    }
}
