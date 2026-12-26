package com.eevdf.capabilities.timelinescreen

import android.graphics.Rect
import android.text.format.DateFormat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.eevdf.capabilities.designsystem.entities.SkeletonIcon
import com.eevdf.capabilities.designsystem.output.DayChart
import com.eevdf.capabilities.designsystem.screens.MenuIcon
import com.eevdf.capabilities.designsystem.screens.PanelRow
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.taskstorage.Timeline
import com.eevdf.kernel.clock.Clock
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.Reply
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The timeline page: which task ran when, and on which device and profile, one day at a time. The page is
 * `assets/screens/timeline.screen.yaml`; the runs come from `task-storage/timeline.read`. It only reads.
 */
@AndroidEntryPoint
class TimelineActivity : ScreenActivity() {

    @Inject lateinit var net: CoreRouter
    @Inject lateinit var clock: Clock

    override val screenName = "timeline"

    private lateinit var screen: ScreenHandle
    private lateinit var chart: DayChart
    private lateinit var next: MenuIcon
    private val port by lazy { net.port(Node("timeline-screen", "timeline-activity.kt")) }
    private val dayFormat = SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault())

    /** 0 is today, -1 yesterday. */
    private var day = 0

    override fun onScreen(screen: ScreenHandle) {
        this.screen = screen
        chart = DayChart(this)
        screen.panel("chart").container.addView(chart)
        val menu = screen.menu("day")
        menu.icon(SkeletonIcon.CHEVRON_LEFT) { move(-1) }
        next = menu.icon(SkeletonIcon.CHEVRON_RIGHT) { move(1) }
        // While the page is open the running task keeps growing, and a sync can bring runs from another device.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) { load(); delay(REFRESH_MS) }
            }
        }
    }

    private fun move(by: Int) {
        if (day + by > 0) return
        day += by
        lifecycleScope.launch { load() }
    }

    private suspend fun load() {
        val shown = day
        val from = startOfDay(shown)
        val to = startOfDay(shown + 1)
        val now = clock.nowEpochMillis()
        screen.menu("day").metric = dayFormat.format(Date(from))
        next.enabled = shown < 0
        val reply = port.call<Fields, Timeline.Answer>(TIMELINE, Fields.of("from" to from, "to" to to, "now" to now))
        if (shown != day) return   // the person already moved on
        val answer = (reply as? Reply.Ok<Timeline.Answer>)?.value
        val log = DayLog(answer ?: Timeline.Answer(emptyList(), null), from, to, now, ::time)
        val nothing = if (answer == null) "The timeline could not be read" else "Nothing recorded on this day"

        screen.panel("chart").showEmpty(if (log.rows.isEmpty()) nothing else null)
        chart.show(
            log.rows.map { row -> DayChart.Row(row.label, row.bars.map { DayChart.Bar(it.start, it.end, it.line) }) },
            log.axisStart, log.axisEnd, log.ticks.map { it to time(it) }, ::reveal,
        )
        screen.panel("log").rows(log.lines.map { PanelRow(it.title, it.detail) }, nothing)
    }

    private fun reveal(line: Int) {
        val row = screen.panel("log").container.getChildAt(line) ?: return
        row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height))
    }

    private fun time(at: Long): String = DateFormat.getTimeFormat(this).format(Date(at))

    private fun startOfDay(offset: Int): Long = Calendar.getInstance().apply {
        timeInMillis = clock.nowEpochMillis()
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, offset)
    }.timeInMillis

    private companion object {
        val TIMELINE = Address("task-storage", "timeline.read")
        const val REFRESH_MS = 30_000L
    }
}
