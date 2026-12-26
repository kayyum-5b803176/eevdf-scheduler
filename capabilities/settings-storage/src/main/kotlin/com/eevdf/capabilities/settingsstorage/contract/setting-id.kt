package com.eevdf.capabilities.settingsstorage.contract

/** How a synced setting is named on every device: `scope|file/key` (7.77.1, out of the sync). Pure. [type] is "phone" or "tablet". */
class SettingId(val type: String, val model: String) {

    /** Null for a setting that is never synced. */
    fun of(file: String, key: String): String? = when (SettingsCatalog.reachOf(file, key)) {
        SettingReach.ALL -> "all|$file/$key"
        SettingReach.SAME_TYPE -> "type=$type|$file/$key"
        SettingReach.SAME_MODEL -> "model=$model|$file/$key"
        SettingReach.NOWHERE -> null
    }

    /** Is [id] for this device, and still a synced setting in this version? */
    fun fits(id: String): Boolean = '|' in id && of(file(id), key(id)) == id

    companion object {
        /** `file/key`, as [SettingsCatalog] lists it. */
        fun path(id: String): String = id.substringAfter('|')
        fun file(id: String): String = path(id).substringBefore('/')
        fun key(id: String): String = path(id).substringAfter('/')
    }
}
