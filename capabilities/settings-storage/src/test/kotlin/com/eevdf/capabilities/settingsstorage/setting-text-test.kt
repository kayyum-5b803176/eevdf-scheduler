package com.eevdf.capabilities.settingsstorage

import com.eevdf.capabilities.settingsstorage.contract.SettingId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingTextTest {
    @Test fun `a value keeps its type`() {
        val odd = setOf("x", "a,b", "say \"hi\"", "c:\\d\\n", "line\nnext\t\r", "\u0001\u2028", "/p/q", "", "$1")
        for (v in listOf<Any>(true, 7, 7L, 0.35f, "a:b|c", "", setOf("x", "y"), emptySet<String>(), odd)) assertEquals(v, SettingText.read(SettingText.write(v)))
        assertEquals(null, SettingText.read(""))
    }

    /** Kept in the shared table since 7.77.0: another spelling would look like a change on every device. */
    @Test fun `sets are written as they always were`() {
        assertEquals("ss:[\"a\\\"b\",\"c\\\\d\",\"e\\nf\\u0001\",\"g/h\"]", SettingText.write(setOf("g/h", "e\nf\u0001", "c\\d", "a\"b")))
    }

    @Test fun `a setting fits only the devices it is for`() {
        val phone = SettingId("phone", "A"); val pad = SettingId("tablet", "B")
        val bubble = phone.of("auto_switch_prefs", "bubble_enabled")!!
        assertTrue(phone.fits(bubble)); assertFalse(pad.fits(bubble))
        assertTrue(pad.fits(phone.of("eevdf_prefs", "allow_edit_enabled")!!))
        assertEquals(null, phone.of("sync_options", "Tasks"))
        assertFalse(phone.fits("type")); assertFalse(phone.fits("at:$bubble"))
    }
}
