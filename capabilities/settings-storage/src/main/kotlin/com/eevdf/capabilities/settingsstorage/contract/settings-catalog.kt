package com.eevdf.capabilities.settingsstorage.contract

/** Where a synced setting applies (7.77.0). Every device keeps all of them; it uses the ones that fit it. */
enum class SettingReach {
    ALL,
    /** Phone to phone, tablet to tablet. */
    SAME_TYPE,
    /** Sizes, positions and folders: only a device of the same model. */
    SAME_MODEL,
    /** True only here and now: never synced. */
    NOWHERE,
}

/** What may happen to a saved setting (7.70.2). */
enum class SettingGroup {
    /** The person's choice; the same everywhere. In the backup, and later in sync. */
    SHARED,
    /** Belongs to this device (sizes, positions, folders). In the backup, never in sync. */
    DEVICE,
    /** Live state, wrong to bring back (a ringing alarm, the last call state). Never in either. */
    TEMPORARY,
}

/**
 * The one list that says what every preferences file is. Pure Kotlin, so it is tested without a phone.
 * A file nobody listed is DEVICE: it is still backed up, and SettingsCatalogTest fails until it is added here.
 */
object SettingsCatalog {

    val FILES: Map<String, SettingGroup> = mapOf(
        "eevdf_prefs" to SettingGroup.SHARED,
        "auto_switch_prefs" to SettingGroup.SHARED,
        "display_settings_prefs" to SettingGroup.SHARED,
        "button_action_prefs" to SettingGroup.SHARED,
        "card_theme_prefs" to SettingGroup.SHARED,
        "theme_color_prefs" to SettingGroup.SHARED,
        "notification_prefs" to SettingGroup.SHARED,
        "wake_prefs" to SettingGroup.SHARED,
        "system_config_prefs" to SettingGroup.SHARED,
        "foreground_user_prefs" to SettingGroup.SHARED,
        "eevdf_feature_flags" to SettingGroup.DEVICE,
        "eevdf_file_manager" to SettingGroup.DEVICE,
        "eevdf_group_task_prefs" to SettingGroup.DEVICE,
        "recent_group_prefs" to SettingGroup.DEVICE,
        "call_switch_state" to SettingGroup.TEMPORARY,         // a phone call in progress
        "class_wake_state" to SettingGroup.TEMPORARY,          // alarms armed right now
        "eevdf_alarm_state_v2" to SettingGroup.TEMPORARY,      // the timer alarm right now
        "eevdf_alarm_delivery_log" to SettingGroup.TEMPORARY,  // a log
        "eevdf_timer_expiry_log" to SettingGroup.TEMPORARY,    // a log
        "sync_options" to SettingGroup.DEVICE,                 // what this profile syncs: in the backup, never synced itself
        "setting_unsaved" to SettingGroup.TEMPORARY,           // changed here and not in the `setting` table yet
        "settings_sync_state" to SettingGroup.TEMPORARY,       // not used since 7.81.0
        "setting_moments" to SettingGroup.TEMPORARY,           // read once since 7.81.0, then empty
        "run_log_prefs" to SettingGroup.TEMPORARY,             // when history was last compacted
        "eevdf_sync" to SettingGroup.TEMPORARY,                // this member's sync identity: two members must never share one
    )

    private val TEMPORARY_KEYS = setOf(
        "auto_switch_prefs/last_call_state", "auto_switch_prefs/bubble_calibrating",
        "eevdf_prefs/last_tab", "eevdf_prefs/locate_session", "eevdf_prefs/screen_snapshot_history",
        "eevdf_prefs/selected_timer_task_id", "eevdf_prefs/selected_timer_task_membership_id",
        "eevdf_prefs/selected_timer_task_symlink_id", "eevdf_prefs/timer_card_manually_hidden",
        "eevdf_prefs/rt_rr_index", "eevdf_prefs/rt_rr_cohort", "eevdf_prefs/multiuser_sync_uri",
    )
    private val TEMPORARY_PREFIXES = listOf("eevdf_prefs/queue_lastrun_")

    private val DEVICE_KEYS = setOf(
        "eevdf_prefs/sound_uri", "eevdf_prefs/notif_delay_sound_uri", "eevdf_prefs/notif_rest_sound_uri",
    )
    private val DEVICE_PREFIXES = listOf(
        "auto_switch_prefs/bubble_x", "auto_switch_prefs/bubble_y", "auto_switch_prefs/bubble_fx_", "auto_switch_prefs/bubble_fy_",
        "display_settings_prefs/cal_", "eevdf_prefs/qexpand_", "eevdf_prefs/sexpand_",
    )

    fun groupOf(file: String): SettingGroup = FILES[file] ?: SettingGroup.DEVICE

    fun groupOf(file: String, key: String): SettingGroup {
        val whole = groupOf(file)
        val path = "$file/$key"
        return when {
            whole == SettingGroup.TEMPORARY || path in TEMPORARY_KEYS || TEMPORARY_PREFIXES.any { path.startsWith(it) } -> SettingGroup.TEMPORARY
            whole == SettingGroup.DEVICE || path in DEVICE_KEYS || DEVICE_PREFIXES.any { path.startsWith(it) } -> SettingGroup.DEVICE
            else -> SettingGroup.SHARED
        }
    }

    /** The on / off options of the main menu, which can be synced or not on their own. */
    val MENU: Set<String> = setOf(
        "eevdf_prefs/allow_edit_enabled", "eevdf_prefs/auto_scroll_enabled", "eevdf_prefs/groups_enabled",
        "eevdf_prefs/global_rotate_enabled", "eevdf_prefs/queue_list_style", "eevdf_prefs/schedule_list_style",
    )

    /** A chosen sound: synced to all, but only used where the file can be opened. */
    val SOUND_FILES: Set<String> = DEVICE_KEYS

    private val SAME_TYPE_KEYS = setOf(
        "auto_switch_prefs/bubble_enabled", "auto_switch_prefs/bubble_draggable", "auto_switch_prefs/bubble_app_list",
        "auto_switch_prefs/call_detection_enabled", "auto_switch_prefs/quick_switch_enabled",
    )

    fun reachOf(file: String, key: String): SettingReach {
        val path = "$file/$key"
        return when {
            file == "sync_options" || !isBackedUp(file, key) -> SettingReach.NOWHERE
            path in SAME_TYPE_KEYS -> SettingReach.SAME_TYPE
            path in SOUND_FILES -> SettingReach.ALL
            file == "eevdf_file_manager" || DEVICE_PREFIXES.any { path.startsWith(it) } -> SettingReach.SAME_MODEL
            else -> SettingReach.ALL
        }
    }

    fun isBackedUp(file: String): Boolean = NAME.matches(file) && groupOf(file) != SettingGroup.TEMPORARY
    fun isBackedUp(file: String, key: String): Boolean = isBackedUp(file) && groupOf(file, key) != SettingGroup.TEMPORARY

    /** A plain file name only: a backup can never name a path outside the preferences folder. */
    private val NAME = Regex("[A-Za-z0-9_.-]+")

    /** What a restore changes in one file. */
    data class Change(val remove: Set<String>, val put: Map<String, Any>)

    /**
     * [replace]: the file becomes what the backup holds. Otherwise only settings never set here are added.
     * Temporary keys are left as they are in both cases, also when an old backup carries them.
     */
    fun plan(file: String, current: Map<String, Any?>, backup: Map<String, Any>, replace: Boolean): Change {
        if (!isBackedUp(file)) return Change(emptySet(), emptyMap())
        val wanted = backup.filterKeys { isBackedUp(file, it) }
        if (!replace) return Change(emptySet(), wanted.filterKeys { it !in current })
        return Change(current.keys.filter { isBackedUp(file, it) && it !in wanted }.toSet(), wanted)
    }
}
