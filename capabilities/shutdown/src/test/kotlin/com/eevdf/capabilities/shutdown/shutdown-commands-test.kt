package com.eevdf.capabilities.shutdown

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShutdownCommandsTest {
    @Test fun `the commands name the app, and the user when it is not the first`() {
        val first = ShutdownCommands("com.eevdf.scheduler.debug", 0)
        assertEquals("adb shell run-as com.eevdf.scheduler.debug rm no_backup/shutdown", first.start)
        assertEquals("adb shell run-as com.eevdf.scheduler.debug ls no_backup", first.check)
        assertEquals("adb shell run-as com.eevdf.scheduler.debug --user 10 rm no_backup/shutdown", ShutdownCommands("com.eevdf.scheduler.debug", 10).start)
    }

    @Test fun `the file the command removes is the one that keeps the app down`() {
        val dir = File.createTempFile("shutdown", "").apply { delete(); mkdirs() }
        try {
            ShutdownSwitch(dir).down(1L)
            assertTrue(File(dir, ShutdownCommands("a", 0).start.substringAfter(" rm ")).delete())
            assertFalse(ShutdownSwitch(dir).isDown())
        } finally { dir.deleteRecursively() }
    }
}
