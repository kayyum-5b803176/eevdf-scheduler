package com.eevdf.capabilities.settingsstorage

/** What has to happen so that this device and the `setting` table say the same (7.81.0). Pure, so it is tested without a phone. */
internal object SettingPlan {

    class Row(val value: String, val changedAt: Long)

    class Plan(
        /** To write to the table: changed here. */
        val save: Map<String, Row>,
        /** To put in use here: the table says so. */
        val use: Map<String, String>,
        /** The marks that are done with. */
        val settled: Set<String>,
    )

    /**
     * [here]: the settings of this device by id. [table]: the rows that fit it. [marks]: changed here and not in the table yet, and when.
     * [oldMoments]: when a setting was changed before there was a table, for the first time it is written.
     */
    fun of(here: Map<String, String>, table: Map<String, Row>, marks: Map<String, Long>, oldMoments: Map<String, Long>): Plan {
        val save = LinkedHashMap<String, Row>(); val use = LinkedHashMap<String, String>(); val settled = HashSet<String>()
        for (id in here.keys + table.keys + marks.keys) {
            val mine = here[id].orEmpty()
            val row = table[id]
            val mark = marks[id]
            when {
                row?.value == mine -> Unit
                row == null -> if (mine.isNotEmpty() || mark != null) save[id] = Row(mine, mark ?: oldMoments[id] ?: 0L)
                // Changed here since. A change made on another device after this one counts more.
                mark != null && mark >= row.changedAt -> save[id] = Row(mine, maxOf(mark, row.changedAt + 1))
                else -> use[id] = row.value
            }
            if (mark != null) settled += id
        }
        return Plan(save, use, settled)
    }
}
