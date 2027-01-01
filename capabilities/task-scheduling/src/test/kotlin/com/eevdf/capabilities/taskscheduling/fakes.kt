package com.eevdf.capabilities.taskscheduling

/** In-memory RR cursor for tests — mirrors the reset-on-cohort-change contract. */
internal class InMemoryRrStateStore : RrStatePort {
    private var cohort: String = ""
    private var index: Int = 0
    override fun currentIndex(cohortKey: String): Int = if (cohort == cohortKey) index else 0
    override fun setIndex(cohortKey: String, index: Int) { cohort = cohortKey; this.index = index }
    override fun clear(cohortKey: String) { cohort = ""; index = 0 }
}
