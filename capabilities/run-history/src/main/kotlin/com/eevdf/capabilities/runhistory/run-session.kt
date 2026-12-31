package com.eevdf.capabilities.runhistory


/**
 * Sealed class representing one completed wall-clock run session.
 *
 * It says when a run began and ended, from real clock times and never from a setting such as the time slice. It credits nothing: history,
 * totals and VRT are worked out from the presses, by task-storage.
 */
sealed class RunSession {

    /** The task this session belongs to. */
    abstract val taskId: String

    /**
     * Wall-clock epoch ms when this run session started.
     * For execute-phase sessions: the epoch when startActualTimer() called TimerState.resume().
     * For recovery sessions: TimerState.Running.startTimeEpoch read from DB.
     */
    abstract val startEpochMs: Long

    /**
     * Wall-clock epoch ms when this run session ended.
     * For execute-phase sessions: the epoch captured at pause or expiry.
     * For recovery sessions: computed from stored epoch + remaining slice.
     */
    abstract val endEpochMs: Long

    /**
     * Actual wall-clock seconds consumed — what this one session lasted.
     *
     * Derived from timestamps, never from timeSliceSeconds.
     * Clamped to ≥ 0 so callers never need to guard against negative values.
     */
    open val wallClockSeconds: Long
        get() = ((endEpochMs - startEpochMs) / 1000L).coerceAtLeast(0L)

    // ── Concrete session types ────────────────────────────────────────────────

    /**
     * User tapped Pause during the execute phase.
     * wallClockSeconds = (pauseEpoch - lastStartEpoch) / 1000 — only this session's delta.
     * Previous sessions (before this pause) were already credited when they paused.
     */
    data class Paused(
        override val taskId:       String,
        override val startEpochMs: Long,
        override val endEpochMs:   Long
    ) : RunSession()

    /**
     * Execute-phase timer reached zero naturally.
     * startEpochMs comes from TimerEngine.ExpiredEvent — the real Running.startTimeEpoch
     * captured before the engine transitions to Expired state.
     * wallClockSeconds = actual remaining slice, NOT timeSliceSeconds.
     */
    data class Expired(
        override val taskId:       String,
        override val startEpochMs: Long,
        override val endEpochMs:   Long
    ) : RunSession()

    /**
     * App-kill recovery path: timer expired while the process was dead.
     * startEpochMs and endEpochMs are computed from the DB-stored Running epoch columns.
     * wallClockSeconds = (expiryEpoch - storedStartEpoch) / 1000 — correctly reflects
     * only the final session, not the full slice.
     */
    data class Recovered(
        override val taskId:       String,
        override val startEpochMs: Long,
        override val endEpochMs:   Long
    ) : RunSession()
}
