package com.eevdf.capabilities.settingsscreens

import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.designsystem.screens.StatusHandle
import com.eevdf.capabilities.settingsstorage.contract.SoundPrefs
import com.eevdf.capabilities.settingsstorage.contract.VibrationPrefs
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.Topics
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Sound and vibration per task type (`assets/screens/profile-settings.screen.yaml`): one tab per profile, the same six cards on
 * each, and three more on Notice (Execute Sound, Wait Sound, Action Volume — these three are not per profile).
 *
 * Every card's id starts with its tab's name; [onScreen] binds all of them in one loop over [profiles], so each tab reads and
 * writes its own profile's keys ([SoundPrefs] / [VibrationPrefs]).
 */
@AndroidEntryPoint
class ProfileSettingsActivity : ScreenActivity() {

    @Inject lateinit var bus: EventBus

    override val screenName = "profile-settings"

    /** [id] is the tab's name as the screen file spells it; [taskType] picks the preference keys. */
    private data class Profile(val id: String, val taskType: String)
    private val profiles = listOf(
        Profile("default", "DEFAULT"),
        Profile("notice", "NOTIFICATION"),
        Profile("alert", "ALARM"),
        Profile("custom", "CUSTOM"),
    )

    private val prefs by lazy { getSharedPreferences("eevdf_prefs", MODE_PRIVATE) }

    /** What to do with the tone the system picker returns; set just before the picker opens. */
    private var onTonePicked: ((Uri?) -> Unit)? = null

    private val toneLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val uri: Uri? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU)
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            else
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            onTonePicked?.invoke(uri)
        }
    }

    override fun onScreen(screen: ScreenHandle) {
        for (p in profiles) bindProfile(screen, p)
        bindNoticeExtras(screen)
    }

    // ── One profile's six cards ───────────────────────────────────────────────

    private fun bindProfile(screen: ScreenHandle, p: Profile) {
        val prefix = SoundPrefs.prefixFor(p.taskType)

        bindTone(
            screen.status("${p.id}-timer-sound"), SoundPrefs.soundUriKey(prefix),
            RingtoneManager.TYPE_ALARM, "Select Timer Sound", "System alarm tone",
        )

        val timeoutKey = SoundPrefs.soundTimeoutKey(prefix)
        screen.slider("${p.id}-sound-timeout").bind(
            get = { prefs.getInt(timeoutKey, SoundPrefs.DEFAULT_SOUND_TIMEOUT).coerceIn(0, 900) },
            set = { prefs.edit().putInt(timeoutKey, it).apply() },
            format = ::formatTimeout,
        )

        val volumeKey = SoundPrefs.soundVolumeKey(prefix)
        screen.slider("${p.id}-volume").bind(
            get = { prefs.getInt(volumeKey, SoundPrefs.DEFAULT_SOUND_VOLUME).coerceIn(0, 100) },
            set = { prefs.edit().putInt(volumeKey, it).apply() },
            format = { "$it%" },
        )

        val fadeKey = SoundPrefs.soundFadeInKey(prefix)
        screen.slider("${p.id}-fade-in").bind(
            get = { prefs.getInt(fadeKey, SoundPrefs.DEFAULT_FADE_IN).coerceIn(0, 300) },
            set = { prefs.edit().putInt(fadeKey, it).apply() },
            format = { if (it == 0) "Off" else formatTimeout(it) },
        )

        val patternKey = VibrationPrefs.vibPatternKey(prefix)
        val pattern = screen.choice("${p.id}-vib-pattern")
        pattern.bind(
            get = {
                val id = prefs.getInt(patternKey, VibrationPrefs.DEFAULT_PATTERN)
                VibrationPrefs.PATTERNS[id.coerceIn(0, VibrationPrefs.PATTERNS.size - 1)].name
            },
            set = { name ->
                val pos = VibrationPrefs.PATTERNS.indexOfFirst { it.name == name }.coerceAtLeast(0)
                prefs.edit().putInt(patternKey, pos).apply()
            },
        )
        pattern.onPreview {
            // vibration.preview-requested (rule 3): this screen has no dependency on the `vibration` capability.
            val patternId = prefs.getInt(patternKey, VibrationPrefs.DEFAULT_PATTERN)
            lifecycleScope.launch { bus.publish(Topics.VIBRATION_PREVIEW_REQUESTED, patternId, "settings-screens") }
        }

        val vibTimeoutKey = VibrationPrefs.vibTimeoutKey(prefix)
        screen.slider("${p.id}-vib-timeout").bind(
            get = { prefs.getInt(vibTimeoutKey, VibrationPrefs.DEFAULT_TIMEOUT_SEC).coerceIn(0, 900) },
            set = { prefs.edit().putInt(vibTimeoutKey, it).apply() },
            format = ::formatTimeout,
        )
    }

    // ── Notice tab only ───────────────────────────────────────────────────────

    private fun bindNoticeExtras(screen: ScreenHandle) {
        bindTone(
            screen.status("notice-execute-sound"), SoundPrefs.KEY_EXECUTE_SOUND_URI,
            RingtoneManager.TYPE_NOTIFICATION, "Select Execute Sound", "System notification tone",
        )
        bindTone(
            screen.status("notice-wait-sound"), SoundPrefs.KEY_WAIT_SOUND_URI,
            RingtoneManager.TYPE_NOTIFICATION, "Select Wait Sound", "System notification tone",
        )
        screen.slider("notice-action-volume").bind(
            get = { prefs.getInt(SoundPrefs.KEY_ACTION_VOLUME, SoundPrefs.DEFAULT_ACTION_VOLUME).coerceIn(0, 100) },
            set = { prefs.edit().putInt(SoundPrefs.KEY_ACTION_VOLUME, it).apply() },
            format = { "$it%" },
        )
    }

    // ── Tones ─────────────────────────────────────────────────────────────────

    /** A tone card: its line is the tone's name, its arrow opens the system picker and saves the pick under [key]. */
    private fun bindTone(card: StatusHandle, key: String, type: Int, pickerTitle: String, fallback: String) {
        fun show() { card.state = resolveRingtoneName(prefs.getString(key, null), fallback) }
        show()
        card.onClick {
            onTonePicked = { uri ->
                prefs.edit().putString(key, uri?.toString()).apply()
                show()
            }
            launchRingtonePicker(prefs.getString(key, null), type, pickerTitle)
        }
    }

    private fun launchRingtonePicker(currentUriStr: String?, type: Int, title: String) {
        val current = currentUriStr?.let { Uri.parse(it) }
        toneLauncher.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, title)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            if (current != null) putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
        })
    }

    private fun resolveRingtoneName(uriStr: String?, fallback: String): String {
        if (uriStr.isNullOrBlank()) return fallback
        return try {
            RingtoneManager.getRingtone(this, Uri.parse(uriStr))?.getTitle(this) ?: "Custom sound"
        } catch (_: Exception) { "Custom sound" }
    }

    private fun formatTimeout(seconds: Int): String = when {
        seconds == 0      -> "No timeout"
        seconds < 60      -> "${seconds}s"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else              -> "${seconds / 60}m ${seconds % 60}s"
    }
}
