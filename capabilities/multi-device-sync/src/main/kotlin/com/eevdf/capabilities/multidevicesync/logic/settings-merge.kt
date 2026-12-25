package com.eevdf.capabilities.multidevicesync.logic

/**
 * Decides what the settings sync does (7.77.0). Pure. A setting is `scope|file/key`; its value is a text, "" when it is not set.
 *
 * Three states are compared: the setting here, the shared one, and what both last agreed on. Changed only here: it is shared. Changed
 * only there: it is used here. Changed on both sides: the newer change wins.
 *
 * **The first time** a device only OFFERS its settings. Among offers the device that began first counts, so updating a second device can
 * never push its old settings over the first one's. Any change a person makes later beats every offer.
 */
internal object SettingsMerge {

    data class Shared(val value: String, val at: Long)

    data class Plan(
        /** To share: a change made by the person, and when. */
        val share: Map<String, Shared>,
        /** To offer: what this device had before it took part. */
        val offer: Map<String, String>,
        /** To use here. */
        val use: Map<String, String>,
        /** What both sides agree on afterwards. [use]d ones count only once they are really in use. */
        val agreed: Map<String, String>,
    )

    /** One row of the shared table. */
    class Row(val id: String, val value: Shared, /** null for a real change */ val offeredBy: String?, val since: Long)

    /** For every setting the value that counts: the newest real change, else the offer of the device that began first. */
    fun shared(rows: List<Row>): Map<String, Shared> =
        rows.groupBy { it.id }.mapValues { (_, all) ->
            (all.firstOrNull { it.offeredBy == null } ?: all.minWith(compareBy({ it.since }, { it.offeredBy }))).value
        }

    fun plan(
        here: Map<String, String>, agreed: Map<String, String>, shared: Map<String, Shared>, changedAt: Map<String, Long>,
        first: Boolean, now: Long, fits: (String) -> Boolean,
    ): Plan {
        val share = HashMap<String, Shared>(); val offer = HashMap<String, String>()
        val use = HashMap<String, String>(); val settled = HashMap<String, String>()
        for (id in (here.keys + agreed.keys + shared.keys).filter(fits)) {
            val mine = here[id].orEmpty()
            val last = agreed[id]
            val theirs = shared[id]
            val time = changedAt[id] ?: now
            when {
                theirs != null && theirs.value == mine -> settled[id] = mine
                // Never compared before and not changed since: what this device happens to have, not a decision. It never overrules.
                last == null && (first || id !in changedAt) -> when {
                    theirs != null -> use[id] = theirs.value
                    mine.isNotEmpty() -> { offer[id] = mine; settled[id] = mine }
                }
                mine != last.orEmpty() -> when {
                    theirs == null || theirs.value == last || time > theirs.at -> { share[id] = Shared(mine, time); settled[id] = mine }
                    else -> use[id] = theirs.value
                }
                theirs != null && theirs.value != last -> use[id] = theirs.value
            }
        }
        return Plan(share, offer, use, settled)
    }
}
