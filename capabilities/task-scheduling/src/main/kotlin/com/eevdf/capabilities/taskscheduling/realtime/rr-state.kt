package com.eevdf.capabilities.taskscheduling

import android.content.SharedPreferences

/**
 * SCHED_RR round-robin cursor persistence. In the reference this lived as a raw
 * `SharedPreferences` read INSIDE the core RtScheduler — a platform import in
 * pure logic. Behind this port, core stays pure and platform decides storage.
 */
internal interface RrStatePort {
    fun currentIndex(cohortKey: String): Int
    fun setIndex(cohortKey: String, index: Int)
    fun clear(cohortKey: String)
}

/**
 * SCHED_RR cursor persistence. In the reference this `SharedPreferences` access
 * lived INSIDE the core scheduler; here it sits behind the [RrStatePort] so the
 * core stays pure. Resets the index when the cohort membership changes (same
 * behaviour as the reference, expressed through the port contract).
 */
internal class SharedPrefsRrStateStore(private val prefs: SharedPreferences) : RrStatePort {

    override fun currentIndex(cohortKey: String): Int {
        val savedCohort = prefs.getString(KEY_COHORT, "") ?: ""
        return if (savedCohort == cohortKey) prefs.getInt(KEY_INDEX, 0) else 0
    }

    override fun setIndex(cohortKey: String, index: Int) {
        prefs.edit().putString(KEY_COHORT, cohortKey).putInt(KEY_INDEX, index).apply()
    }

    override fun clear(cohortKey: String) {
        prefs.edit().remove(KEY_COHORT).remove(KEY_INDEX).apply()
    }

    private companion object {
        const val KEY_INDEX = "rt_rr_index"
        const val KEY_COHORT = "rt_rr_cohort"
    }
}
