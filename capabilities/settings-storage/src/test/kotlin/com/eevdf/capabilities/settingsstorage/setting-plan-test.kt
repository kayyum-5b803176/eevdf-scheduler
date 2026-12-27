package com.eevdf.capabilities.settingsstorage

import com.eevdf.capabilities.settingsstorage.SettingPlan.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingPlanTest {
    private val id = "all|eevdf_prefs/groups_enabled"
    private fun plan(here: String?, table: Row?, mark: Long? = null, moment: Long? = null) = SettingPlan.of(
        listOfNotNull(here?.let { id to it }).toMap(), listOfNotNull(table?.let { id to it }).toMap(),
        listOfNotNull(mark?.let { id to it }).toMap(), listOfNotNull(moment?.let { id to it }).toMap(),
    )

    @Test fun `a tap is saved with its time`() {
        val p = plan("b:true", Row("b:false", 100), mark = 200)
        assertEquals("b:true", p.save[id]!!.value); assertEquals(200L, p.save[id]!!.changedAt); assertTrue(p.use.isEmpty()); assertEquals(setOf(id), p.settled)
    }

    @Test fun `what another device changed is used here`() = assertEquals(mapOf(id to "b:false"), plan("b:true", Row("b:false", 100)).use)

    @Test fun `changed on both - the later one counts`() {
        assertEquals(mapOf(id to "b:false"), plan("b:true", Row("b:false", 300), mark = 200).use)
        assertEquals("b:true", plan("b:true", Row("b:false", 100), mark = 200).save[id]!!.value)
    }

    @Test fun `the first rows carry the old moment, or no time at all`() {
        assertEquals(50L, plan("b:true", null, moment = 50).save[id]!!.changedAt)
        assertEquals(0L, plan("b:true", null).save[id]!!.changedAt)
    }

    @Test fun `a setting that was removed is saved as not set`() = assertEquals("", plan(null, Row("b:true", 100), mark = 200).save[id]!!.value)

    @Test fun `nothing to do when both say the same, and the mark is done with`() {
        val p = plan("b:true", Row("b:true", 100), mark = 200)
        assertTrue(p.save.isEmpty() && p.use.isEmpty()); assertEquals(setOf(id), p.settled)
    }
}
