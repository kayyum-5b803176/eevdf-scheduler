package com.eevdf.capabilities.statsscreens

import androidx.lifecycle.lifecycleScope
import com.eevdf.capabilities.designsystem.screens.ScreenActivity
import com.eevdf.capabilities.designsystem.screens.ScreenHandle
import com.eevdf.capabilities.runhistory.RunLogDao
import com.eevdf.capabilities.taskscheduling.LoadPlug
import com.eevdf.capabilities.taskscheduling.QuotaPlug
import com.eevdf.capabilities.taskstorage.TaskDao
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Node
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Task statistics. The page is `assets/screens/stats.screen.yaml` (three tabs of cards); each tab's class loads its numbers and
 * fills the cards. Nothing here builds a view.
 */
@AndroidEntryPoint
class StatsActivity : ScreenActivity() {

    @Inject lateinit var taskDao: TaskDao
    @Inject lateinit var runLogDao: RunLogDao
    @Inject lateinit var clock: com.eevdf.kernel.clock.Clock
    @Inject lateinit var net: CoreRouter

    override val screenName = "stats"

    override fun onScreen(screen: ScreenHandle) {
        val boxes = net.port(Node("stats-screens", "stats-activity.kt"))
        StatsOverviewTab(this, lifecycleScope, screen, taskDao, runLogDao, clock, boxes.connect(QuotaPlug.READ))
        StatsChartsTab(this, lifecycleScope, screen, taskDao, runLogDao, clock, boxes.connect(LoadPlug.READ))
        StatsCalendarTab(this, lifecycleScope, screen, taskDao, runLogDao, clock)
    }
}
