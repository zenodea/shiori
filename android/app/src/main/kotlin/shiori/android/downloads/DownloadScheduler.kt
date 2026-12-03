package shiori.android.downloads

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

internal data class Plan(
    val need: Need,
    val wifiOnly: Boolean,
    val visible: Boolean,
    val networkAllowed: Boolean,
    /** Only here so a job the system refused while the app was still opening is asked for again. */
    val resumes: Int = 0,
    /** The user stopped the app in the Task Manager and has not opened it since. */
    val stoppedByUser: Boolean = false,
)

/**
 * Asks the system for a [Host]. From Android 14 on that is a user-initiated data transfer job, which
 * only an app on screen may schedule; before, a foreground service. The resume job is a plain
 * persisted job for everything else: process death, reboot, waiting for a network or for space.
 */
internal class DownloadScheduler(private val context: Context) {
    private val jobs = context.getSystemService(JobScheduler::class.java)

    fun apply(plan: Plan) {
        when {
            plan.need == Need.NONE || plan.stoppedByUser -> {
                stopTransfer()
                jobs.cancel(RESUME_JOB)
            }
            plan.need == Need.SPACE -> {
                stopTransfer()
                scheduleResume(plan.wifiOnly, SPACE_CHECK_MS)
            }
            Build.VERSION.SDK_INT >= 34 -> planTransferJob(plan)
            else -> planService(plan)
        }
    }

    private fun planTransferJob(plan: Plan) {
        val planned = jobs.getPendingJob(TRANSFER_JOB)?.wifiOnly
        val running = if (plan.visible && planned != plan.wifiOnly) scheduleTransfer(plan.wifiOnly) else planned != null
        // The transfer job comes back by itself after the process dies, but Android 16 and 17 were seen
        // leaving it ready and not started until something else happened. The resume job is that something.
        scheduleResume(plan.wifiOnly, if (running) SAFETY_NET_MS else 0)
    }

    private fun planService(plan: Plan) {
        when {
            !plan.networkAllowed -> {
                stopTransfer()
                scheduleResume(plan.wifiOnly)
            }
            DownloadService.isRunning || DownloadService.start(context) -> scheduleResume(plan.wifiOnly, SAFETY_NET_MS)
            else -> scheduleResume(plan.wifiOnly)
        }
    }

    private fun stopTransfer() {
        if (Build.VERSION.SDK_INT >= 34) jobs.cancel(TRANSFER_JOB) else DownloadService.stop(context)
    }

    private fun scheduleTransfer(wifiOnly: Boolean): Boolean =
        Build.VERSION.SDK_INT >= 34 && schedule(builder(TRANSFER_JOB, wifiOnly).setUserInitiated(true))

    /** Ends a resume job that found no space. */
    fun checkSpaceLater(wifiOnly: Boolean) {
        jobs.cancel(RESUME_JOB)
        scheduleResume(wifiOnly, SPACE_CHECK_MS)
    }

    /** For a resume job that was not needed. A new one: the system makes one that asks to run again wait longer each time. */
    fun renewSafetyNet(wifiOnly: Boolean) {
        jobs.cancel(RESUME_JOB)
        scheduleResume(wifiOnly, SAFETY_NET_MS)
    }

    private fun scheduleResume(wifiOnly: Boolean, delayMillis: Long = 0) {
        val existing = jobs.getPendingJob(RESUME_JOB)
        // Scheduling again would stop the one that is running.
        if (existing != null && existing.wifiOnly == wifiOnly && existing.minLatencyMillis <= delayMillis) return
        schedule(builder(RESUME_JOB, wifiOnly).setBackoffCriteria(RESUME_BACKOFF_MS, JobInfo.BACKOFF_POLICY_LINEAR).apply {
            if (delayMillis > 0) setMinimumLatency(delayMillis)
        })
    }

    private fun builder(id: Int, wifiOnly: Boolean) =
        JobInfo.Builder(id, ComponentName(context, DownloadJobService::class.java))
            .setRequiredNetworkType(if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setExtras(PersistableBundle().apply { putBoolean(WIFI_ONLY, wifiOnly) })

    private fun schedule(job: JobInfo.Builder): Boolean =
        try {
            jobs.schedule(job.build()) == JobScheduler.RESULT_SUCCESS
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }

    private val JobInfo.wifiOnly: Boolean get() = extras.getBoolean(WIFI_ONLY)

    companion object {
        const val TRANSFER_JOB = 4101
        const val RESUME_JOB = 4102
        const val WIFI_ONLY = "wifi_only"
        private const val SPACE_CHECK_MS = 30 * 60_000L
        private const val SAFETY_NET_MS = 2 * 60_000L
        private const val RESUME_BACKOFF_MS = 30_000L
    }
}
