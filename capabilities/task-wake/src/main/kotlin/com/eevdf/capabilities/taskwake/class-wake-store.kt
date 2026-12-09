package com.eevdf.capabilities.taskwake

import android.content.Context
import com.eevdf.kernel.eventbus.ClassWakeCause

/**
 * A class wake that has been announced and is not settled yet: either waiting because the current task
 * is not outranked, or shown on the preempt card and waiting for an answer. [shown] survives a restart so a
 * card that was up comes back instead of being forgotten.
 */
internal data class PendingClassWake(
    val taskId: String,
    val cause: ClassWakeCause,
    val atEpochMs: Long,
    val shown: Boolean = false,
) {
    /** One wake episode: what a dismissal is remembered against. */
    val episode: String get() = "${cause.name}:$taskId:$atEpochMs"
}

/**
 * A class END (deadline budget spent / realtime window closed while something of it runs) that has been announced and is
 * not settled yet. [taskId] is the class task that ended; [shown] survives a restart so a card that was up comes back.
 */
internal data class PendingClassEnd(
    val taskId: String,
    val kind: ClassEndRules.Kind,
    val atEpochMs: Long,
    val shown: Boolean = false,
) {
    /** One end episode: what a dismissal is remembered against. */
    val episode: String get() = "END_${kind.name}:$taskId:$atEpochMs"
}

/** The text form of the store's entries, kept apart from Android so it can be tested. */
internal object ClassWakeCodec {
    private const val SEP = '\u001F'

    fun encode(p: PendingClassWake): String = listOf(p.taskId, p.cause.name, p.atEpochMs, if (p.shown) 1 else 0).joinToString(SEP.toString())

    fun decode(raw: String): PendingClassWake? {
        val f = raw.split(SEP)
        if (f.size != 4) return null
        val cause = runCatching { ClassWakeCause.valueOf(f[1]) }.getOrNull() ?: return null
        val at = f[2].toLongOrNull() ?: return null
        return PendingClassWake(f[0], cause, at, f[3] == "1")
    }

    fun encodeEnd(p: PendingClassEnd): String = listOf(p.taskId, p.kind.name, p.atEpochMs, if (p.shown) 1 else 0).joinToString(SEP.toString())

    fun decodeEnd(raw: String): PendingClassEnd? {
        val f = raw.split(SEP)
        if (f.size != 4) return null
        val kind = runCatching { ClassEndRules.Kind.valueOf(f[1]) }.getOrNull() ?: return null
        val at = f[2].toLongOrNull() ?: return null
        return PendingClassEnd(f[0], kind, at, f[3] == "1")
    }

    fun encodeDismissed(episode: String, atMs: Long): String = "$episode$SEP$atMs"

    /** (episode, dismissedAtMs) or null when malformed. */
    fun decodeDismissed(raw: String): Pair<String, Long>? {
        val i = raw.lastIndexOf(SEP)
        if (i <= 0) return null
        val at = raw.substring(i + 1).toLongOrNull() ?: return null
        return raw.substring(0, i) to at
    }
}

/**
 * task-wake's own small memory for class wakes: what is pending, and which episodes the person dismissed.
 * SharedPreferences, not the database: it is a handful of short strings, it needs no migration, and it
 * must be readable the moment a cold process is started by an alarm. Device-local, like the wake table.
 */
internal class ClassWakeStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    @Synchronized fun pending(): List<PendingClassWake> =
        prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty().mapNotNull { ClassWakeCodec.decode(it) }

    @Synchronized fun savePending(all: Collection<PendingClassWake>) {
        prefs.edit().putStringSet(KEY_PENDING, all.map { ClassWakeCodec.encode(it) }.toSet()).apply()
    }

    @Synchronized fun pendingEnds(): List<PendingClassEnd> =
        prefs.getStringSet(KEY_ENDS_PENDING, emptySet()).orEmpty().mapNotNull { ClassWakeCodec.decodeEnd(it) }

    @Synchronized fun savePendingEnds(all: Collection<PendingClassEnd>) {
        prefs.edit().putStringSet(KEY_ENDS_PENDING, all.map { ClassWakeCodec.encodeEnd(it) }.toSet()).apply()
    }

    /**
     * The class ENDS the planned alarm stands for (a realtime window about to close, a deadline budget about to be
     * spent while something of it runs). Kept — not recomputed when the alarm fires — because a window that has just
     * closed can no longer be asked when it closed, and a cold process knows nothing of what was planned.
     */
    @Synchronized fun armedEnds(): List<PendingClassEnd> =
        prefs.getStringSet(KEY_ENDS_ARMED, emptySet()).orEmpty().mapNotNull { ClassWakeCodec.decodeEnd(it) }

    @Synchronized fun saveArmedEnds(all: Collection<PendingClassEnd>) {
        prefs.edit().putStringSet(KEY_ENDS_ARMED, all.map { ClassWakeCodec.encodeEnd(it) }.toSet()).apply()
    }

    /**
     * The instant the class-wake alarm was last armed for (0 = none armed). AlarmManager forgets its alarms when the
     * phone is switched off or the app is force-stopped; this is what is left, so a target that is already past at the
     * next start is known to have been missed.
     */
    @Synchronized fun armedAt(): Long = prefs.getLong(KEY_ARMED_AT, 0L)

    @Synchronized fun setArmedAt(epochMs: Long) {
        prefs.edit().putLong(KEY_ARMED_AT, epochMs).apply()
    }

    @Synchronized fun isDismissed(episode: String): Boolean =
        prefs.getStringSet(KEY_DISMISSED, emptySet()).orEmpty().any { ClassWakeCodec.decodeDismissed(it)?.first == episode }

    @Synchronized fun dismiss(episode: String, nowMs: Long) {
        val kept = prefs.getStringSet(KEY_DISMISSED, emptySet()).orEmpty()
            .mapNotNull { ClassWakeCodec.decodeDismissed(it) }
            .filter { nowMs - it.second < KEEP_DISMISSED_MS }
            .sortedByDescending { it.second }
            .take(MAX_DISMISSED - 1)
        val all = kept.map { ClassWakeCodec.encodeDismissed(it.first, it.second) } + ClassWakeCodec.encodeDismissed(episode, nowMs)
        prefs.edit().putStringSet(KEY_DISMISSED, all.toSet()).apply()
    }

    private companion object {
        const val NAME = "class_wake_state"
        const val KEY_PENDING = "pending"
        const val KEY_ENDS_PENDING = "ends_pending"
        const val KEY_ENDS_ARMED = "ends_armed"
        const val KEY_DISMISSED = "dismissed"
        const val KEY_ARMED_AT = "armed_at"
        const val MAX_DISMISSED = 200
        const val KEEP_DISMISSED_MS = 14L * 24 * 60 * 60 * 1000
    }
}
