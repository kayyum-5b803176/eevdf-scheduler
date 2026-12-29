package com.eevdf.kernel.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every bus v2 message ends with a word of [Action] (7.77.2), so the names cannot drift apart. */
class ActionTest {

    @Test
    fun `a name is a thing and one of the listed actions, or only the action`() {
        for (good in listOf("settings.apply", "call-switch-mode.read", "timer.changed", "start")) assertTrue(good, Action.names(good))
        for (bad in listOf("shared-use", "press", "settings.use", "settings-read", ".read", "a.b.read", "Settings.read", "changed", "a/b.read")) assertFalse(bad, Action.names(bad))
    }

    @Test
    fun `every address and multicast in the app follows the list`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        val address = Regex("Address\\(\\s*\"([a-z-]+)\"((?:\\s*,\\s*(?:\"[^\"]+\"|[A-Za-z.]+))*)\\s*,\\s*\"([^\"]+)\"\\s*\\)")
        val found = listOf("capabilities", "app", "composition").flatMap { File(root, it).walkTopDown().toList() }
            .filter { it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath }
            .flatMap { f -> address.findAll(f.readText()).map { f.name to it.groupValues[3] } }
        assertTrue("no addresses found", found.size > 100)
        assertEquals(emptyList<Any>(), found.filterNot { Action.names(it.second) })
        for (m in listOf(Multicasts.TIMER_RUNNING_CHANGED, Multicasts.SETTINGS_CHANGED, Multicasts.WAKE_CHANGED, Multicasts.TASK_CHANGED, Multicasts.RADIO_CHANGED, Multicasts.CONNECTION_CHANGED, Multicasts.SYNC_STATUS_CHANGED, Multicasts.MERGED_DATA_CHANGED, Multicasts.SYNC_NEWS_CHANGED, Multicasts.SCREEN_CHANGED, Multicasts.SERVICE_CLAIM_CHANGED, Multicasts.ALARM_CHANGED)) assertEquals(Action.CHANGED.word, m.name)
    }
}
