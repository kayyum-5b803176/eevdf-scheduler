package com.eevdf.capabilities.addtaskscreen
import org.junit.Assert.*
import org.junit.Test
/** The rules the task screen checks typed text with (task-input.kt). */
class TaskInputTest {
    @Test fun parse() {
        assertEquals(1800L, parseQuotaInput("30m")); assertEquals(93600L, parseQuotaInput("1d2h")); assertEquals(90L, parseQuotaInput("90"))
        assertEquals(0L, parseQuotaInput("")); assertEquals(0L, parseQuotaInput("abc")); assertEquals(365L*86400, parseQuotaInput("999d"))
        assertEquals("1d 4h", formatQuotaDuration(100800L)); assertEquals("0s", formatQuotaDuration(0))
        assertEquals(90L, parseDelayInput("01-30")); assertEquals(300L, parseDelayInput("99-00")); assertEquals(0L, parseDelayInput(""))
        assertEquals("1m 30s", formatDelaySecs(90)); assertEquals("2 min", formatDelaySecs(120)); assertEquals("0s (no delay)", formatDelaySecs(0))
    }
    @Test fun checks() {
        assertNull(TaskChecks.duration("", false)); assertNotNull(TaskChecks.duration("", true)); assertNotNull(TaskChecks.duration("90x", false)); assertNull(TaskChecks.duration("2h", true))
        assertNull(TaskChecks.delay("")); assertNull(TaskChecks.delay("01-30")); assertNotNull(TaskChecks.delay("06-00")); assertNotNull(TaskChecks.delay("ab"))
        assertNull(TaskChecks.quota("", "")); assertNull(TaskChecks.quota("2h", "1d")); assertNotNull(TaskChecks.quota("2d", "1d")); assertNotNull(TaskChecks.quota("2h", "")); assertNotNull(TaskChecks.quota("x", "1d"))
        assertNull(TaskChecks.share("", 0.0)); assertNull(TaskChecks.share("12.5", 50.0)); assertNotNull(TaskChecks.share("60", 50.0)); assertNotNull(TaskChecks.share("0", 0.0)); assertNotNull(TaskChecks.share("abc", 0.0))
        assertNotNull(TaskChecks.shareWarning("50", 49.99)); assertNull(TaskChecks.shareWarning("10", 0.0))
        assertNull(TaskChecks.whole("4", 1, 64)); assertNotNull(TaskChecks.whole("0", 1, 64)); assertNotNull(TaskChecks.whole("65", 1, 64)); assertNotNull(TaskChecks.whole("", 1, 64))
        assertNull(TaskChecks.deadline("10m", "30m", "")); assertNotNull(TaskChecks.deadline("1h", "30m", "")); assertNotNull(TaskChecks.deadline("", "30m", "")); assertNotNull(TaskChecks.deadline("10m", "", ""))
        assertNotNull(TaskChecks.realtime(0)); assertNull(TaskChecks.realtime(2)); assertNull(TaskChecks.activation("")); assertNull(TaskChecks.activation("07:30")); assertNotNull(TaskChecks.activation("24:00")); assertNotNull(TaskChecks.activation("1:2:3:4")); assertEquals(Triple(7,30,0), parseActivation("7:30")); assertEquals("07:30:00", formatActivation(7,30,0))
    }
}
