package com.eevdf.capabilities.statsscreens

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.output.CalendarDay
import com.eevdf.capabilities.designsystem.output.StatRows
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.runhistory.RunDailySummary
import com.eevdf.capabilities.runhistory.RunLogDao
import com.eevdf.capabilities.runhistory.RunLogEntry
import com.eevdf.capabilities.taskstorage.Task
import com.eevdf.capabilities.taskstorage.TaskDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/**
 * The Calendar tab of the statistics screen (stats.screen.yaml): a month card with previous and next icons, the month grid in a
 * panel, and a panel for the day you tap. This class draws the grid and fills the day panel in the saved theme's colors.
 */
class StatsCalendarTab(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val screen: ScreenHandle,
    private val taskDao: TaskDao,
    private val runLogDao: RunLogDao,
    private val clock: com.eevdf.kernel.clock.Clock,
) {
    private val month   = screen.menu("month")
    private val detail  = screen.panel("day-detail")

    private companion object { const val FALLBACK_TASK_COLOR = "#9E9E9E" }

    // ── Views ─────────────────────────────────────────────────────────────────
    private val calendar         = screen.calendar("calendar").grid
    private val llDetailSessions = detail.container
    private val tvDetailEmpty: TextView = detail.empty.also { it.text = "No sessions on this day" }

    // ── Timezone — LOCAL throughout (user sees local time) ────────────────────
    private val localTz: TimeZone = TimeZone.getDefault()

    // ── Display calendar anchored to 1st of month in LOCAL tz ────────────────
    private val displayCal: Calendar = Calendar.getInstance(TimeZone.getDefault()).apply {
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0);      set(Calendar.MILLISECOND, 0)
    }

    /**
     * One timed segment that belongs to exactly one calendar day.
     * Sessions crossing midnight are split: each piece becomes its own SessionSummary.
     */
    private data class SessionSummary(
        val taskId:       String,
        val durationSecs: Long,
        val startMs:      Long,       // wall-clock start of THIS segment
        val isFromRunLog: Boolean     // true = has a real HH:mm; false = compacted daily row
    )

    /** key = startOfLocalDay epoch-ms */
    private var daySessionMap: Map<Long, List<SessionSummary>> = emptyMap()
    private var taskById:      Map<String, Task>               = emptyMap()

    private val palette = listOf(
        "#1565C0", "#E65100", "#1B5E20", "#880E4F", "#006064",
        "#4A148C", "#F57F17", "#37474F", "#B71C1C", "#33691E"
    )
    private var taskColorMap: Map<String, String> = emptyMap()

    // ── Formatters ────────────────────────────────────────────────────────────
    private val monthFmt  = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    private val detailFmt = SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault())
    private val timeFmt   = SimpleDateFormat("HH:mm", Locale.getDefault()).apply {
        timeZone = TimeZone.getDefault()
    }


    init {
        detail.visible = false

        month.icon(SkeletonIcon.CHEVRON_LEFT) {
            displayCal.add(Calendar.MONTH, -1)
            renderCalendar()
        }
        month.icon(SkeletonIcon.CHEVRON_RIGHT) {
            val now = Calendar.getInstance(localTz)
            if (displayCal.get(Calendar.YEAR) < now.get(Calendar.YEAR) ||
                (displayCal.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
                 displayCal.get(Calendar.MONTH) < now.get(Calendar.MONTH))) {
                displayCal.add(Calendar.MONTH, 1)
                renderCalendar()
            }
        }
        month.metric = monthFmt.format(displayCal.time)
        loadData()
    }

    // ── Data Loading ──────────────────────────────────────────────────────────

    private fun loadData() {
        scope.launch {
            val nowMs      = clock.nowEpochMillis()
            val tasks      = withContext(Dispatchers.IO) { taskDao.getAllTasksForStats() }
            val logEntries = withContext(Dispatchers.IO) { runLogDao.getEntriesInRange(0L, nowMs) }
            val dailyRows  = withContext(Dispatchers.IO) { runLogDao.getDailyInRange(0L) }

            taskById = tasks.associateBy { it.id }

            val activeTasks = tasks.filter { !it.isGroup && it.runCount > 0 }
                .sortedByDescending { it.totalRunTime }
            taskColorMap = activeTasks.mapIndexed { i, t ->
                t.id to if (i < palette.size) palette[i] else "#9E9E9E"
            }.toMap()

            daySessionMap = buildDaySessionMap(logEntries, dailyRows)
            renderCalendar()
        }
    }

    /**
     * Build the per-day session map with midnight-boundary splitting.
     *
     * Rule: data belongs to the LOCAL calendar day that it occurred in.
     * Example: session 23:00→01:00 → 1 h on day D, 1 h on day D+1.
     */
    private fun buildDaySessionMap(
        logEntries: List<RunLogEntry>,
        dailyRows:  List<RunDailySummary>
    ): Map<Long, List<SessionSummary>> {

        val map = mutableMapOf<Long, MutableList<SessionSummary>>()

        // 1. Midnight-split every raw run_log entry
        for (e in logEntries) {
            for (seg in splitAtMidnight(e.taskId, e.startEpoch, e.durationSecs)) {
                map.getOrPut(seg.dayEpoch) { mutableListOf() }
                    .add(SessionSummary(seg.taskId, seg.segSecs, seg.startMs, isFromRunLog = true))
            }
        }

        // 2. Compacted daily rows — only fill (task, day) pairs not already covered
        val covered = map.flatMap { (day, segs) -> segs.map { it.taskId to day } }.toHashSet()
        for (d in dailyRows) {
            val localDay = startOfLocalDay(d.dayEpoch)
            if ((d.taskId to localDay) !in covered) {
                map.getOrPut(localDay) { mutableListOf() }
                    .add(SessionSummary(d.taskId, d.totalSecs, localDay, isFromRunLog = false))
            }
        }

        return map
    }

    // ── Midnight-split ────────────────────────────────────────────────────────

    private data class Seg(
        val dayEpoch: Long,      // startOfLocalDay for this piece
        val taskId:   String,
        val segSecs:  Long,
        val startMs:  Long       // actual wall-clock start of this piece
    )

    private fun splitAtMidnight(taskId: String, startMs: Long, durationSecs: Long): List<Seg> {
        if (durationSecs <= 0L) return emptyList()
        val endMs  = startMs + durationSecs * 1_000L
        val result = mutableListOf<Seg>()
        var curMs  = startMs
        while (curMs < endMs) {
            val dayEpoch     = startOfLocalDay(curMs)
            val nextMidnight = dayEpoch + 86_400_000L
            val segEndMs     = minOf(endMs, nextMidnight)
            val segSecs      = (segEndMs - curMs) / 1_000L
            if (segSecs > 0L) result.add(Seg(dayEpoch, taskId, segSecs, curMs))
            curMs = nextMidnight
        }
        return result
    }

    private fun startOfLocalDay(ms: Long): Long {
        val c = Calendar.getInstance(localTz)
        c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0);      c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    // ── Calendar Rendering ────────────────────────────────────────────────────

    /** Works out the month's days (today, ahead, the task dots) and hands them to the grid, which draws them. */
    private fun renderCalendar() {
        month.metric = monthFmt.format(displayCal.time)
        detail.visible = false

        val nowCal     = Calendar.getInstance(localTz)
        val dispYear   = displayCal.get(Calendar.YEAR)
        val dispMonth  = displayCal.get(Calendar.MONTH)
        val cal = Calendar.getInstance(localTz).also {
            it.set(dispYear, dispMonth, 1, 0, 0, 0); it.set(Calendar.MILLISECOND, 0)
        }
        val firstDow    = cal.get(Calendar.DAY_OF_WEEK) - 1
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)

        fun dayStart(day: Int): Calendar = Calendar.getInstance(localTz).also {
            it.set(dispYear, dispMonth, day, 0, 0, 0); it.set(Calendar.MILLISECOND, 0)
        }
        val epochs = HashMap<Int, Long>()
        val sessionsOf = HashMap<Int, List<SessionSummary>>()
        val days = (1..daysInMonth).map { n ->
            val start = dayStart(n)
            val isToday = dispYear == nowCal.get(Calendar.YEAR) && dispMonth == nowCal.get(Calendar.MONTH) &&
                n == nowCal.get(Calendar.DAY_OF_MONTH)
            val isFuture = start.after(nowCal)
            epochs[n] = start.timeInMillis
            val sessions = if (isFuture) emptyList() else daySessionMap[start.timeInMillis] ?: emptyList()
            sessionsOf[n] = sessions
            val tasks = sessions.groupBy { it.taskId }.entries
                .sortedByDescending { (_, s) -> s.sumOf { it.durationSecs } }.map { it.key }
            CalendarDay(n, isToday, isFuture, tasks.take(3).map { taskColor(it) }, more = tasks.size > 3)
        }
        calendar.show(
            firstDow, days,
            onTap  = { n -> showDayDetail(epochs.getValue(n), sessionsOf.getValue(n), showRunLog = false) },
            onHold = { n -> showDayDetail(epochs.getValue(n), sessionsOf.getValue(n), showRunLog = true) },
        )
    }

    /** A task's dot color: data (one hue for each task), the same in every theme; a gray for a task with no color yet. */
    private fun taskColor(taskId: String): Int = Color.parseColor(taskColorMap[taskId] ?: FALLBACK_TASK_COLOR)

    // ── Day Detail Panel ──────────────────────────────────────────────────────

    /**
     * [showRunLog] = false (tap)       → task name + total for the day
     * [showRunLog] = true  (long-press) → above + indented "• HH:mm  (dur)" for each segment
     */
    private fun showDayDetail(dayEpoch: Long, sessions: List<SessionSummary>, showRunLog: Boolean) {
        detail.visible = true
        detail.title = detailFmt.format(Date(dayEpoch)) + "  ·  " + (if (showRunLog) "run times" else "overview")

        llDetailSessions.removeAllViews()

        if (sessions.isEmpty()) {
            tvDetailEmpty.visibility    = View.VISIBLE
            llDetailSessions.visibility = View.GONE
            scrollToDetail(); return
        }
        tvDetailEmpty.visibility    = View.GONE
        llDetailSessions.visibility = View.VISIBLE

        // Per-task, ordered by total duration desc
        sessions.groupBy { it.taskId }
            .entries.sortedByDescending { (_, s) -> s.sumOf { it.durationSecs } }
            .forEach { (taskId, taskSessions) ->
                val name      = taskById[taskId]?.name ?: "[deleted]"
                val totalSecs = taskSessions.sumOf { it.durationSecs }

                // Summary line — always shown
                llDetailSessions.addView(StatRows.session(ctx, name, formatDur(totalSecs), taskColor(taskId)))

                // Run-log bullet lines — only in long-press mode, only for raw entries
                if (showRunLog) {
                    val segs = taskSessions.filter { it.isFromRunLog }.sortedBy { it.startMs }
                    if (segs.isNotEmpty()) llDetailSessions.addView(StatRows.runLines(ctx, segs.map { seg ->
                        val startStr = if (seg.startMs > 86_400_000L * 2) timeFmt.format(Date(seg.startMs)) else "--:--"
                        "• $startStr  (${formatDur(seg.durationSecs)})"
                    }))
                }
            }

        scrollToDetail()
    }

    private fun scrollToDetail() { screen.reveal("day-detail") }

    // ── Format ────────────────────────────────────────────────────────────────

    private fun formatDur(s: Long): String {
        if (s <= 0L) return "0s"
        var r = s
        val d = r / 86_400L; r %= 86_400L
        val h = r / 3_600L;  r %= 3_600L
        val m = r / 60L;     val sec = r % 60L
        return buildList {
            if (d > 0) add("${d}d"); if (h > 0) add("${h}h")
            if (m > 0) add("${m}m"); if (sec > 0 && d == 0L) add("${sec}s")
        }.take(2).joinToString(" ").ifEmpty { "<1m" }
    }
}
