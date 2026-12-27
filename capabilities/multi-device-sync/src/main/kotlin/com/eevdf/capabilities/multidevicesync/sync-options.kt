package com.eevdf.capabilities.multidevicesync

import android.content.Context

/** What this profile syncs (7.77.0). Kept with the app's settings, so a backup holds it; never synced itself. */
internal class SyncOptions(context: Context) {
    private val prefs = context.getSharedPreferences("sync_options", Context.MODE_PRIVATE)
    fun has(what: String): Boolean = prefs.getBoolean(what, true)
    fun chosen(): Set<String> = ALL.filterTo(LinkedHashSet()) { has(it) }
    fun choose(chosen: Set<String>) = prefs.edit().apply { for (w in ALL) putBoolean(w, w in chosen) }.apply()

    companion object {
        const val TASKS = "Tasks"
        const val SETTINGS = "Settings"
        const val MENU = "Menu"
        val ALL = listOf(TASKS, SETTINGS, MENU)
    }
}
