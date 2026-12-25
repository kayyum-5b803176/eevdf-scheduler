package com.eevdf.capabilities.backuprestore

import android.content.Context
import com.eevdf.capabilities.settingsstorage.contract.SettingsCatalog
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Backs up and restores the app's settings. It finds the preferences files on the phone itself, so a new feature's settings are
 * included without a change here; [SettingsCatalog] only says what to leave out (live state). Values carry a type tag, so they come
 * back as exactly the type they were.
 */
object SettingsBackup {

    private const val VERSION = 2

    // ── Export ────────────────────────────────────────────────────────────────

    fun exportJson(context: Context): String {
        val root = JSONObject()
        root.put("settingsVersion", VERSION)
        val files = JSONObject()
        for (name in filesOnPhone(context)) {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val entries = JSONObject()
            for ((key, value) in prefs.all) {
                if (value == null || !SettingsCatalog.isBackedUp(name, key)) continue
                entries.put(key, encode(value))
            }
            files.put(name, entries)
        }
        root.put("prefs", files)
        return root.toString(2)
    }

    /** Every settings file that exists, plus the listed ones (a file may not be written to disk yet). */
    private fun filesOnPhone(context: Context): List<String> {
        val found = File(context.applicationInfo.dataDir, "shared_prefs").list().orEmpty()
            .filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }
        return (found + SettingsCatalog.FILES.keys).distinct().filter { SettingsCatalog.isBackedUp(it) }.sorted()
    }

    /** Encodes a value with a type tag so it round-trips to the exact prefs type. */
    private fun encode(value: Any): JSONObject = JSONObject().apply {
        when (value) {
            is Boolean -> { put("t", "b"); put("v", value) }
            is Int     -> { put("t", "i"); put("v", value) }
            is Long    -> { put("t", "l"); put("v", value) }
            is Float   -> { put("t", "f"); put("v", value.toDouble()) }
            is String  -> { put("t", "s"); put("v", value) }
            is Set<*>  -> {
                put("t", "ss")
                put("v", JSONArray().apply { value.forEach { put(it.toString()) } })
            }
            else -> { put("t", "s"); put("v", value.toString()) } // defensive fallback
        }
    }

    private fun decode(cell: JSONObject): Any? = when (cell.optString("t")) {
        "b"  -> cell.optBoolean("v")
        "i"  -> cell.optInt("v")
        "l"  -> cell.optLong("v")
        "f"  -> cell.optDouble("v").toFloat()
        "s"  -> cell.optString("v")
        "ss" -> cell.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet<String>()
        else -> null
    }

    // ── Import ────────────────────────────────────────────────────────────────

    /**
     * [replace] makes every settings file in the backup equal to the backup; otherwise only settings never set on this phone are
     * added. A file the backup does not have is not touched. Uses commit(), and a write that fails is an error, not a silence.
     */
    fun importJson(context: Context, json: String, replace: Boolean) {
        val files = JSONObject(json).optJSONObject("prefs") ?: return
        for (name in files.keys()) {
            if (!SettingsCatalog.isBackedUp(name)) continue
            val entries = files.optJSONObject(name) ?: continue
            val backup = HashMap<String, Any>()
            for (key in entries.keys()) entries.optJSONObject(key)?.let(::decode)?.let { backup[key] = it }
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val change = SettingsCatalog.plan(name, prefs.all, backup, replace)
            if (change.remove.isEmpty() && change.put.isEmpty()) continue
            val editor = prefs.edit()
            change.remove.forEach { editor.remove(it) }
            for ((key, value) in change.put) when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int     -> editor.putInt(key, value)
                is Long    -> editor.putLong(key, value)
                is Float   -> editor.putFloat(key, value)
                is String  -> editor.putString(key, value)
                is Set<*>  -> editor.putStringSet(key, value.map { it.toString() }.toSet())
            }
            check(editor.commit()) { "$name could not be written" }
        }
    }
}
