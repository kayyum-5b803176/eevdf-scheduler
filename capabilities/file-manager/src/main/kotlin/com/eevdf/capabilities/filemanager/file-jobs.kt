package com.eevdf.capabilities.filemanager

import com.eevdf.kernel.network.Node
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.eventbus.ForegroundClaimResult
import com.eevdf.kernel.eventbus.EventBus
import com.eevdf.kernel.eventbus.ForegroundServiceRequest
import com.eevdf.kernel.eventbus.ForegroundServiceType
import com.eevdf.kernel.eventbus.NotificationContent
import com.eevdf.kernel.eventbus.NotificationIconKind
import com.eevdf.kernel.eventbus.NotificationImportance
import com.eevdf.kernel.eventbus.Topics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import com.eevdf.kernel.network.Fields
import com.eevdf.kernel.network.toFields

/**
 * Runs the file manager's long jobs (copy, move, delete, zip, extract) off the main thread, one at a time, in a scope
 * that outlives the screen. A large job also holds a claim on the foreground service, so leaving the app does not
 * stop it. The screen listens while it is open; a job that finishes with no screen open simply ends.
 */
object FileJobs {

    interface Listener {
        /** Worker thread. */
        fun onProgress(title: String, done: Long, total: Long, current: String)
        /** Worker thread. */
        fun onFinished(title: String, result: OpResult)
        /** Worker thread; may block while the user decides. */
        fun askConflict(target: File): Resolution
    }

    private const val CAPABILITY_ID = "file-manager"
    private const val OWNER = "file-job"
    private val CLAIM_START = Address("foreground-service", "claim.start")
    private val CLAIM_STOP = Address("foreground-service", "claim.stop")
    private const val NOTIFICATION_ID = 7431
    private const val CHANNEL_ID = "eevdf_file_job"
    private const val SERVICE_FROM_BYTES = 16L * 1024L * 1024L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var listener: Listener? = null
    @Volatile private var control: JobControl? = null
    @Volatile private var title: String? = null

    val isRunning: Boolean get() = control != null
    val runningTitle: String? get() = title

    fun attach(l: Listener) { listener = l }
    fun detach(l: Listener) { if (listener === l) listener = null }
    fun cancel() { control?.cancel() }

    /** Starts [work] unless a job is already running. False when it did not start. */
    fun start(jobTitle: String, net: CoreRouter, work: (JobControl, ProgressSink, ConflictResolver) -> OpResult): Boolean {
        val ctl = JobControl()
        val port = net.port(Node("file-manager", "file-jobs.kt"))
        synchronized(this) {
            if (control != null) return false
            control = ctl
            title = jobTitle
        }
        scope.launch {
            var claimed = false
            var lastPercent = -10
            val sink = ProgressSink { done, total, current ->
                listener?.onProgress(jobTitle, done, total, current)
                if (total >= SERVICE_FROM_BYTES) {
                    val percent = if (total > 0) (done * 100 / total).toInt() else 0
                    if (!claimed || percent >= lastPercent + 5) {
                        claimed = true
                        lastPercent = percent
                        scope.launch { port.call<Fields, ForegroundClaimResult>(CLAIM_START, claim(jobTitle, percent).toFields()) }
                    }
                }
            }
            val resolver = ConflictResolver { target -> listener?.askConflict(target) ?: Resolution(Choice.KEEP_BOTH) }
            val result = try {
                work(ctl, sink, resolver)
            } catch (e: Exception) {
                OpResult(failed = listOf(e.message ?: "The job failed"))
            }
            if (claimed) port.call<String, Unit>(CLAIM_STOP, OWNER)
            control = null
            title = null
            listener?.onFinished(jobTitle, result)
        }
        return true
    }

    private fun claim(jobTitle: String, percent: Int) = ForegroundServiceRequest(
        ownerId = OWNER,
        type = ForegroundServiceType.DATA_SYNC,
        content = NotificationContent(
            id = NOTIFICATION_ID,
            channelId = CHANNEL_ID,
            channelName = "File operations",
            importance = NotificationImportance.LOW,
            title = jobTitle,
            text = "$percent%",
            icon = NotificationIconKind.SYNC,
            ongoing = true,
            silent = true,
        ),
    )
}
