package com.eevdf.capabilities.backuprestore

import com.eevdf.capabilities.settingsstorage.contract.SettingGroup
import com.eevdf.capabilities.settingsstorage.contract.SettingsCatalog
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {

    private fun root(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) dir = dir.parentFile
        return dir ?: error("no repository root")
    }

    @Test fun `every preferences file in the code is in the catalog`() {
        val direct = Regex("getSharedPreferences\\(\\s*\"([^\"]+)\"")
        val named = Regex("const val (?:PREFS|PREFS_NAME|NAME)\\s*=\\s*\"([^\"]+)\"")
        val used = HashSet<String>()
        File(root(), "capabilities").walkTopDown().filter { it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath }.forEach { f ->
            val text = f.readText()
            direct.findAll(text).forEach { used += it.groupValues[1] }
            if ("getSharedPreferences(" in text) named.findAll(text).forEach { used += it.groupValues[1] }
        }
        assertTrue("found only $used", used.size >= 20)
        assertEquals("add these to SettingsCatalog.FILES", emptySet<String>(), used - SettingsCatalog.FILES.keys)
    }

    @Test fun `replace makes settings equal to the backup and leaves live state alone`() {
        val c = SettingsCatalog.plan(
            "auto_switch_prefs",
            mapOf("call_slot" to "A", "quick_switch_enabled" to true, "last_call_state" to "IDLE"),
            mapOf("call_slot" to "B", "last_call_state" to "OFFHOOK"), replace = true,
        )
        assertEquals(setOf("quick_switch_enabled"), c.remove)
        assertEquals(mapOf<String, Any>("call_slot" to "B"), c.put)
    }

    @Test fun `add missing never overwrites a setting that is set here`() {
        val c = SettingsCatalog.plan("wake_prefs", mapOf("rearm_on_boot" to false), mapOf("rearm_on_boot" to true, "class_wake_deadline" to true), replace = false)
        assertEquals(emptySet<String>(), c.remove)
        assertEquals(mapOf<String, Any>("class_wake_deadline" to true), c.put)
    }

    @Test fun `an unknown file is backed up, the sync identity and paths never are`() {
        assertTrue(SettingsCatalog.isBackedUp("brand_new_feature"))
        assertFalse(SettingsCatalog.isBackedUp("eevdf_sync"))
        assertFalse(SettingsCatalog.isBackedUp("../databases/x"))
        assertEquals(SettingGroup.DEVICE, SettingsCatalog.groupOf("eevdf_prefs", "sound_uri"))
        assertEquals(SettingGroup.SHARED, SettingsCatalog.groupOf("eevdf_prefs", "sound_volume"))
    }

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> entries.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private fun fails(block: () -> Unit) = try { block(); false } catch (e: Exception) { true }

    @Test fun `a backup is accepted only when it is whole and holds the same database`() {
        val crc = BackupCheck.crcOf("data".byteInputStream())
        val good = zip("database.db" to "data", "settings.json" to "{}")
        val need = setOf("database.db", "settings.json")
        BackupCheck.verify(ByteArrayInputStream(good), "database.db", crc, need)
        assertTrue(fails { BackupCheck.verify(ByteArrayInputStream(zip("database.db" to "date", "settings.json" to "{}")), "database.db", crc, need) })
        assertTrue(fails { BackupCheck.verify(ByteArrayInputStream(zip("database.db" to "data")), "database.db", crc, need) })
        assertTrue(fails { BackupCheck.verify(ByteArrayInputStream(good.copyOf(20)), "database.db", crc, need) })
    }
}
