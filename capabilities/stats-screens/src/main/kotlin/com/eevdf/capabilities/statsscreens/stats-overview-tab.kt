package com.eevdf.capabilities.statsscreens

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.eevdf.capabilities.taskscheduling.QuotaAnswer
import com.eevdf.capabilities.taskscheduling.QuotaQuestion
import com.eevdf.capabilities.taskscheduling.QuotaState
import com.eevdf.kernel.network.Line
import com.eevdf.capabilities.designsystem.entities.Tone
import com.eevdf.capabilities.designsystem.output.StatRows
import com.eevdf.capabilities.designsystem.screens.PanelHandle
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
 * The Overview tab of the statistics screen (stats.screen.yaml): the analysis window, four figures and ten cards of rows. The
 * screen file decides what is on the page and the theme how it looks; this class loads the numbers and fills the panels.
 *
 * With "Group" on in the main menu, a card lists groups: a tap opens one in that card, ‹ and › go back and forward ([DrillCard],
 * [StatsTree]). A percentage is always the share of all tracked time, never of the open group.
 */
class StatsOverviewTab(
    private val ctx: Context,
    private val scope: CoroutineScope,
    screen: ScreenHandle,
    private val taskDao: TaskDao,
    private val runLogDao: RunLogDao,
    private val clock: com.eevdf.kernel.clock.Clock,
    private val quota: Line<QuotaQuestion, QuotaAnswer>,
) {
    private val colors = StatRows.colors(ctx)
    private val window         = screen.menu("window")
    private val totalRuntime   = screen.stat("total-runtime")
    private val totalRuns      = screen.stat("total-runs")
    private val activeTasks    = screen.stat("active-tasks")
    private val avgRun         = screen.stat("avg-run")

    private val cards = listOf(
        DrillCard(screen.panel("distribution"), ::renderDistribution),
        DrillCard(screen.panel("most-frequent"), ::renderMostFrequent),
        DrillCard(screen.panel("least-frequent"), ::renderLeastFrequent),
        DrillCard(screen.panel("untouched"), ::renderUntouched),
        DrillCard(screen.panel("quota-violations"), ::renderQuotaViolators),
        DrillCard(screen.panel("switching"), ::renderSwitching),
        DrillCard(screen.panel("window-activity"), ::renderWindowActivity),
        DrillCard(screen.panel("peak-day"), ::renderPeakDay),
        DrillCard(screen.panel("streaks"), ::renderStreaks),
    )
    private val llWeekday = screen.panel("weekday").container

    private var windowSeconds: Long = 7L * 86_400L

    /** What the cards show, loaded once for a window; opening a group only counts it again. */
    private class Loaded(
        val leafTasks: List<Task>,
        val tasks: List<Task>,
        val tree: StatsTree,
        /** Every run in the window, and those of tasks that still exist. */
        val logEntries: List<RunLogEntry>,
        val leafLogEntries: List<RunLogEntry>,
        /** The summarised days in the window, and the same with the runs that are not summarised yet. */
        val windowDaily: List<RunDailySummary>,
        val effectiveDaily: List<RunDailySummary>,
        val nowMs: Long,
    ) {
        private val byId = tasks.associateBy { it.id }
        fun nameOf(id: String): String = byId[id]?.name ?: "[deleted]"
        fun task(id: String): Task? = byId[id]
    }

    private var loaded: Loaded? = null

    /** A card that can open a group. Each card is at its own level and keeps it when the window changes. */
    private inner class DrillCard(private val panel: PanelHandle, private val render: (Rows, Loaded) -> Unit) {
        private val steps = StatsSteps()

        fun show() {
            val data = loaded ?: return
            // The group was deleted, or "Group" was switched off.
            if (steps.level?.let { data.tree.opens(it) } == false) steps.reset()
            panel.container.removeAllViews()
            render(Rows(panel.container, data.tree, steps.level) { group -> steps.open(group); show() }, data)
            if (!data.tree.grouped) panel.noSteps()
            else panel.steps(
                back = if (steps.canBack) ({ steps.back(); show() }) else null,
                forward = if (steps.canForward) ({ steps.forward(); show() }) else null,
            )
        }
    }

    /** One card's rows at one level. */
    private inner class Rows(private val container: LinearLayout, tree: StatsTree, val level: String?, private val open: (String) -> Unit) {
        private val opens: (String) -> Boolean = tree::opens
        val isEmpty: Boolean get() = container.childCount == 0

        private fun onOpen(id: String): (() -> Unit)? = if (opens(id)) ({ open(id) }) else null

        fun bar(id: String, label: String, sublabel: String, percent: Int, color: Int, divider: Boolean) =
            container.addView(StatRows.bar(ctx, label, sublabel, percent, color, divider, onOpen(id)))

        fun stat(id: String, primary: String, value: String, meta: String, tone: Tone) =
            container.addView(StatRows.stat(ctx, primary, value, meta, tone, onOpen(id)))

        /** A row that is not one task or group (a switch between two). */
        fun plain(primary: String, value: String, meta: String, tone: Tone) = container.addView(StatRows.stat(ctx, primary, value, meta, tone))

        fun label(text: String) = container.addView(makeLabel(text))
        fun empty(message: String) = container.addView(makeEmpty(message))
    }

    init {
        window.entry.set("7d")
        window.metric = "Showing last ${formatDur(windowSeconds)}"
        window.entry.onSubmit {
            val p = parseStatsWindow(window.entry.text)
            window.entry.error = if (p == null) "Invalid range" else null
            if (p != null) { windowSeconds = p; loadStats() }
        }
        loadStats()
    }

    // ── Data loading ──────────────────────────────────────────────────────────

    private fun loadStats() {
        val dao = taskDao
        val rld = runLogDao
        scope.launch {
            val nowMs  = clock.nowEpochMillis()
            val fromMs = nowMs - windowSeconds * 1_000L
            val tasks         = withContext(Dispatchers.IO) { dao.getAllTasksForStats() }
            val logEntries    = withContext(Dispatchers.IO) { rld.getEntriesInRange(fromMs, nowMs) }
            val allLogEntries = withContext(Dispatchers.IO) { rld.getEntriesInRange(0L, nowMs) }
            val dailyAll      = withContext(Dispatchers.IO) { rld.getDailyInRange(0L) }
            renderStats(tasks, logEntries, allLogEntries, dailyAll, fromMs, nowMs)
        }
    }

    // ── Render orchestrator (mirrors improved new StatsActivity logic) ─────────

    private fun renderStats(
        tasks: List<Task>,
        logEntries: List<RunLogEntry>,
        allLogEntries: List<RunLogEntry>,
        dailyAll: List<RunDailySummary>,
        fromMs: Long,
        nowMs: Long
    ) {
        window.metric = "Showing last ${formatDur(windowSeconds)}"

        val leafTasks       = tasks.filter { !it.isGroup }
        // Window-filtered slices
        val windowDailyRows = dailyAll.filter { it.dayEpoch >= fromMs }

        // Window header stats (leaf tasks only — groups never appear in run_log)
        val leafIds         = leafTasks.map { it.id }.toHashSet()
        val leafLogEntries  = logEntries.filter { it.taskId in leafIds }
        val leafWindowDaily = windowDailyRows.filter { it.taskId in leafIds }

        val windowRunSecs  = leafLogEntries.sumOf { it.durationSecs } +
                             leafWindowDaily.sumOf { it.totalSecs }
        val windowRunCount = leafLogEntries.size + leafWindowDaily.sumOf { it.runCount }
        val windowTaskIds  = (leafLogEntries.map { it.taskId } +
                              leafWindowDaily.map { it.taskId }).distinct()
        val avgPerTask     = if (windowTaskIds.isNotEmpty()) windowRunSecs / windowTaskIds.size else 0L

        totalRuntime.value = formatDur(windowRunSecs)
        totalRuns.value    = "$windowRunCount"
        activeTasks.value  = "${windowTaskIds.size}"
        avgRun.value       = formatDur(avgPerTask)

        // Window-scoped weekday totals
        val windowWeekdayTots    = buildEffectiveWeekdayTots(leafLogEntries, windowDailyRows)
        val windowEffectiveDaily = buildEffectiveDailyAll(leafLogEntries, windowDailyRows)

        // The main menu's "Group", the same key the edit page reads.
        val grouped = ctx.getSharedPreferences("eevdf_prefs", Context.MODE_PRIVATE).getBoolean("groups_enabled", false)
        loaded = Loaded(
            leafTasks, tasks, StatsTree(tasks.map { StatsNode(it.id, it.parentId, it.isGroup) }, grouped),
            logEntries, leafLogEntries, windowDailyRows, windowEffectiveDaily, nowMs,
        )
        cards.forEach { it.show() }
        renderWeekdayHeatmap(windowWeekdayTots)
    }

    // ── Section renderers ─────────────────────────────────────────────────────

    private fun renderDistribution(rows: Rows, d: Loaded) {
        val total  = d.leafTasks.sumOf { it.totalRunTime }
        val byRow  = LinkedHashMap<String, Long>()
        d.leafTasks.forEach { t -> d.tree.rowOf(t.id, rows.level)?.let { byRow[it] = (byRow[it] ?: 0L) + t.totalRunTime } }
        val sorted = byRow.entries.sortedByDescending { it.value }
        sorted.take(10).forEachIndexed { i, (id, secs) ->
            val share = if (total > 0) (secs * 1000L / total) / 10.0 else 0.0
            rows.bar(id, d.nameOf(id), "${formatDur(secs)}  ($share%)",
                share.toInt(), priorityColor(d.task(id)?.priority ?: 0), i < minOf(9, sorted.size - 1))
        }
        if (rows.isEmpty) rows.empty("No runtime data yet")
    }

    private class Frequency(val secs: Long, val runs: Int)

    private fun frequency(rows: Rows, d: Loaded): List<Map.Entry<String, Frequency>> {
        val stats = LinkedHashMap<String, Frequency>()
        fun add(id: String, secs: Long, runs: Int) {
            val c = stats[id]
            stats[id] = Frequency((c?.secs ?: 0L) + secs, (c?.runs ?: 0) + runs)
        }
        d.tree.runs(d.leafLogEntries, rows.level).forEach { add(it.taskId, it.durationSecs, 1) }
        d.tree.days(d.windowDaily, rows.level).forEach { add(it.taskId, it.totalSecs, it.runCount) }
        return stats.entries.sortedByDescending { it.value.runs }
    }

    private fun renderMostFrequent(rows: Rows, d: Loaded) {
        frequency(rows, d).take(5).forEach { (id, stat) ->
            val avg = if (stat.runs > 0) stat.secs / stat.runs else 0L
            rows.stat(id, d.nameOf(id), "${stat.runs} runs", "avg ${formatDur(avg)}/run", Tone.GOOD)
        }
        if (rows.isEmpty) rows.empty("No run data in selected window")
    }

    private fun renderLeastFrequent(rows: Rows, d: Loaded) {
        frequency(rows, d).reversed().take(5).forEach { (id, stat) ->
            rows.stat(id, d.nameOf(id), "${stat.runs} run${if (stat.runs == 1) "" else "s"}", "${formatDur(stat.secs)} total", Tone.BAD)
        }
        if (rows.isEmpty) rows.empty("No run data in selected window")
    }

    private fun renderUntouched(rows: Rows, d: Loaded) {
        val lastRunFmt     = SimpleDateFormat("EEE dd-MM-yyyy", Locale.getDefault())
        val activeInWindow = (d.leafLogEntries.map { it.taskId } + d.windowDaily.map { it.taskId }).toHashSet()
        val lastEndByTask  = d.leafLogEntries
            .groupBy { it.taskId }
            .mapValues { (_, entries) -> entries.maxOf { it.startEpoch + it.durationSecs * 1_000L } }

        // A group was last touched when the last of the tasks inside it was.
        val lastEndByRow = LinkedHashMap<String, Long>()
        d.leafTasks.filter { it.totalRunTime >= 1_000L && it.id in activeInWindow }.forEach { t ->
            val row = d.tree.rowOf(t.id, rows.level) ?: return@forEach
            val end = lastEndByTask[t.id] ?: t.startTimeEpoch.coerceAtLeast(0L)
            lastEndByRow[row] = maxOf(lastEndByRow[row] ?: 0L, end)
        }
        lastEndByRow.entries
            .map { (id, end) -> Triple(id, end, if (end > 0L) (d.nowMs - end) / 1_000L else -1L) }
            .sortedByDescending { it.third }
            .take(8)
            .forEach { (id, end, idleSec) ->
                rows.stat(id, d.nameOf(id),
                    if (idleSec >= 0L) formatDur(idleSec) else "never run",
                    if (end > 0L) "${lastRunFmt.format(Date(end))}  last run" else "never run", Tone.IDLE)
            }
        if (rows.isEmpty) rows.empty("No qualifying tasks in selected window")
    }

    private fun renderQuotaViolators(rows: Rows, d: Loaded) {
        val nowMs = clock.nowEpochMillis()
        val quotas = d.tasks.filter { it.quotaSeconds > 0L }.associateWith { quota.ask(it.quotaQuestion(nowMs)) }
        val over  = quotas.filterValues { it.state == QuotaState.OVER }.entries.sortedByDescending { it.value.beyondSeconds }.map { it.key }
        val near  = quotas.filterValues { it.state == QuotaState.NEARLY }.entries.sortedByDescending { it.value.percent }.map { it.key }
        fun here(t: Task) = d.tree.rowOf(t.id, rows.level) == t.id
        /** How many of [list] are deeper inside each group of this level. */
        fun inside(list: List<Task>): Map<String, Int> =
            list.mapNotNull { t -> d.tree.rowOf(t.id, rows.level)?.takeIf { it != t.id } }.groupingBy { it }.eachCount()

        over.filter(::here).forEach { t ->
            val beyond = quotas.getValue(t).beyondSeconds
            rows.stat(t.id, t.name, "-${formatDur(beyond)} over",
                "+${beyond * 100L / t.quotaSeconds}% over limit  (${formatDur(t.quotaSeconds)})", Tone.OVER)
        }
        val overInside = inside(over)
        val nearInside = inside(near)
        (overInside.keys + nearInside.keys).sortedByDescending { overInside[it] ?: 0 }.forEach { id ->
            val o = overInside[id] ?: 0
            val n = nearInside[id] ?: 0
            rows.stat(id, d.nameOf(id), "${o + n} inside", "$o over limit  |  $n near limit", if (o > 0) Tone.OVER else Tone.WARN)
        }
        near.filter(::here).forEach { t ->
            rows.stat(t.id, t.name, "${quotas.getValue(t).percent}% used",
                "${formatDur(quotas.getValue(t).leftSeconds)} left  (${formatDur(t.quotaSeconds)})", Tone.WARN)
        }
        if (rows.isEmpty) rows.empty("No quota violations")
    }

    private fun renderSwitching(rows: Rows, d: Loaded) {
        val entries = d.tree.runs(d.logEntries, rows.level)
        if (entries.isEmpty()) {
            rows.empty("No run history in selected window")
            return
        }
        val avgSession = entries.sumOf { it.durationSecs } / entries.size
        rows.label("Avg session length: ${formatDur(avgSession)}")

        data class SwitchPair(val from: String, val to: String)
        val pairCount = mutableMapOf<SwitchPair, Int>()
        val switchIns = mutableMapOf<String, Int>()
        for (e in entries) {
            val prev = e.prevTaskId
            if (prev == null || prev == e.taskId) continue
            val p = SwitchPair(prev, e.taskId)
            pairCount[p] = (pairCount[p] ?: 0) + 1
            switchIns[e.taskId] = (switchIns[e.taskId] ?: 0) + 1
        }
        rows.label("Total context switches: ${pairCount.values.sum()}")

        pairCount.entries.sortedByDescending { it.value }.take(5).forEach { (p, n) ->
            rows.plain("${d.nameOf(p.from)}  →  ${d.nameOf(p.to)}", "${n}x", "switched $n time${if (n == 1) "" else "s"}", Tone.INFO)
        }
        switchIns.entries.sortedByDescending { it.value }.take(3).let { list ->
            if (list.isNotEmpty()) {
                rows.label("Most interrupted:")
                list.forEach { (id, n) -> rows.stat(id, d.nameOf(id), "$n switch-ins", "in window", Tone.BAD) }
            }
        }
        entries.groupBy { it.taskId }
            .filterValues { it.size >= 3 }
            .mapValues { (_, es) -> es.sumOf { it.durationSecs } / es.size }
            .entries.sortedByDescending { it.value }.take(3).let { list ->
                if (list.isNotEmpty()) {
                    rows.label("Deepest focus (avg session):")
                    list.forEach { (id, avg) -> rows.stat(id, d.nameOf(id), "${formatDur(avg)}/run", "deep focus", Tone.GOOD) }
                }
            }
    }

    private fun renderWindowActivity(rows: Rows, d: Loaded) {
        // The share is of everything tracked in the window, at every level.
        val total = (d.leafLogEntries.sumOf { it.durationSecs } + d.windowDaily.sumOf { it.totalSecs }).coerceAtLeast(1L)
        val secs  = LinkedHashMap<String, Long>()
        d.tree.runs(d.leafLogEntries, rows.level).forEach { e -> secs[e.taskId] = (secs[e.taskId] ?: 0L) + e.durationSecs }
        d.tree.days(d.windowDaily, rows.level).forEach { s -> secs[s.taskId] = (secs[s.taskId] ?: 0L) + s.totalSecs }
        val sorted = secs.entries.sortedByDescending { it.value }
        sorted.take(10).forEachIndexed { i, (id, s) ->
            val share = (s * 100L / total).toInt()
            rows.bar(id, d.nameOf(id), "${formatDur(s)}  ($share%)", share, colors.cognitive, i < minOf(9, sorted.size - 1))
        }
        if (rows.isEmpty) rows.empty("No activity in selected window")
    }

    private fun renderPeakDay(rows: Rows, d: Loaded) {
        val dayFmt = SimpleDateFormat("EEE dd-MM-yyyy", Locale.getDefault())
        d.tree.days(d.effectiveDaily, rows.level).groupBy { it.taskId }
            .mapValues { (_, days) -> days.maxByOrNull { it.totalSecs }!! }
            .entries.sortedByDescending { it.value.totalSecs }.take(8)
            .forEach { (id, day) ->
                rows.stat(id, d.nameOf(id), formatDur(day.totalSecs),
                    "${dayFmt.format(Date(day.dayEpoch))}  |  ${day.runCount} run${if (day.runCount == 1) "" else "s"}", Tone.PEAK)
            }
        if (rows.isEmpty) rows.empty("No daily history in selected window")
    }

    private fun renderWeekdayHeatmap(tots: List<RunLogDao.WeekdayTotal>) {
        llWeekday.removeAllViews()
        if (tots.isEmpty()) { llWeekday.addView(makeEmpty("Not enough history yet")); return }
        val dn   = listOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val maxS = tots.maxOf { it.totalSecs }.coerceAtLeast(1L)
        val map  = tots.associateBy { it.weekDay }
        for (d in 1..7) {
            val row  = map[d]
            val secs = row?.totalSecs ?: 0L
            val pct  = (secs * 100L / maxS).toInt()
            llWeekday.addView(makeBarRow(
                dn.getOrElse(d) { "?" },
                if (secs > 0) "${formatDur(secs)}  (${row?.runCount ?: 0} runs)" else "no data",
                pct,
                colors.heat(pct),
                d < 7))
        }
    }

    private fun renderStreaks(rows: Rows, d: Loaded) {
        if (d.effectiveDaily.isEmpty()) { rows.empty("Not enough history yet"); return }
        val utc   = TimeZone.getTimeZone("UTC")
        val dayMs = 86_400_000L
        fun startOfDay(ms: Long): Long {
            val c = Calendar.getInstance(utc); c.timeInMillis = ms
            c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0);      c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
        val today     = startOfDay(d.nowMs)
        val daysByRow = d.tree.days(d.effectiveDaily, rows.level).groupBy { it.taskId }
            .mapValues { (_, days) -> days.map { it.dayEpoch }.toSortedSet() }
        daysByRow.mapValues { (_, days) ->
            var s = 0; var cur = today
            while (days.contains(cur)) { s++; cur -= dayMs }; s
        }.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(8)
            .forEach { (id, streak) ->
                val total = daysByRow[id]?.size ?: 0
                rows.stat(id, d.nameOf(id),
                    "$streak day${if (streak == 1) "" else "s"}",
                    "current streak  |  $total total active days",
                    when { streak >= 30 -> Tone.GOOD; streak >= 7 -> Tone.GOOD_MID
                           streak >= 3  -> Tone.WARN; else -> Tone.GREY })
            }
        if (rows.isEmpty) rows.empty("No active streaks")
    }

    // ── Data helpers (mirrors improved StatsActivity) ─────────────────────────

    private fun buildEffectiveDailyAll(
        logEntries: List<RunLogEntry>,
        dailyAll: List<RunDailySummary>
    ): List<RunDailySummary> {
        val utc = TimeZone.getTimeZone("UTC")
        fun startOfDay(ms: Long): Long {
            val c = Calendar.getInstance(utc); c.timeInMillis = ms
            c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0);      c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
        val existingKeys = dailyAll.map { it.taskId to it.dayEpoch }.toHashSet()
        val syntheticRows = logEntries
            .groupBy { it.taskId to startOfDay(it.startEpoch) }
            .filter { (key, _) -> key !in existingKeys }
            .map { (key, entries) ->
                val (taskId, dayEpoch) = key
                val cal = Calendar.getInstance(utc).also { it.timeInMillis = dayEpoch }
                RunDailySummary(
                    taskId        = taskId,
                    dayEpoch      = dayEpoch,
                    totalSecs     = entries.sumOf { it.durationSecs },
                    runCount      = entries.size,
                    switchInCount = entries.count { it.prevTaskId != null && it.prevTaskId != taskId },
                    weekDay       = cal.get(Calendar.DAY_OF_WEEK)
                )
            }
        return dailyAll + syntheticRows
    }

    private fun buildEffectiveWeekdayTots(
        logEntries: List<RunLogEntry>,
        dailyRows: List<RunDailySummary>
    ): List<RunLogDao.WeekdayTotal> {
        val utc = TimeZone.getTimeZone("UTC")
        fun weekDayOf(entry: RunLogEntry): Int {
            if (entry.weekDay > 0) return entry.weekDay
            return Calendar.getInstance(utc).also { it.timeInMillis = entry.startEpoch }
                .get(Calendar.DAY_OF_WEEK)
        }
        val merged = mutableMapOf<Int, RunLogDao.WeekdayTotal>()
        // Seed from compacted daily rows
        dailyRows.groupBy { it.weekDay }.forEach { (day, rows) ->
            if (day > 0) merged[day] = RunLogDao.WeekdayTotal(
                weekDay   = day,
                totalSecs = rows.sumOf { it.totalSecs },
                runCount  = rows.sumOf { it.runCount }
            )
        }
        // Merge recent run_log entries (not yet compacted)
        logEntries.groupBy { weekDayOf(it) }.forEach { (day, entries) ->
            val existing = merged[day]
            merged[day] = if (existing == null)
                RunLogDao.WeekdayTotal(day, entries.sumOf { it.durationSecs }, entries.size)
            else RunLogDao.WeekdayTotal(
                weekDay   = day,
                totalSecs = existing.totalSecs + entries.sumOf { it.durationSecs },
                runCount  = existing.runCount  + entries.size
            )
        }
        return merged.values.sortedBy { it.weekDay }
    }

    // ── View helpers (drawn by the design system in the saved theme) ──────────

    private fun makeBarRow(label: String, sublabel: String, percent: Int, barColor: Int, showDivider: Boolean): View =
        StatRows.bar(ctx, label, sublabel, percent, barColor, showDivider)

    private fun makeLabel(text: String): TextView = StatRows.heading(ctx, text)

    private fun makeEmpty(msg: String): TextView = StatRows.empty(ctx, msg)

    // ── Formatting helpers ────────────────────────────────────────────────────

    private fun formatDur(s: Long): String {
        if (s <= 0L) return "0s"
        var r = s
        val d = r / 86_400L; r %= 86_400L
        val h = r / 3_600L;  r %= 3_600L
        val m = r / 60L;     val sec = r % 60L
        return buildList {
            if (d > 0) add("${d}d"); if (h > 0) add("${h}h")
            if (m > 0) add("${m}m"); if (sec > 0) add("${sec}s")
        }.take(2).joinToString(" ").ifEmpty { "0s" }
    }

    /** A task's priority color: data, the same in every theme (one hue per priority). */
    private fun priorityColor(p: Int): Int = Color.parseColor(when (p) {
        1 -> "#9C27B0"; 2 -> "#3F51B5"; 3 -> "#2196F3"
        4 -> "#4CAF50"; 5 -> "#FF9800"; 6 -> "#F57F17"
        7 -> "#F44336"; else -> "#1565C0"
    })
}
