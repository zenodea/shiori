package shiori.android.downloads

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import shiori.android.ShioriApplication

/** Holds the process while the queue runs: the transfer job (Android 14 on) and the resume job. */
class DownloadJobService : JobService() {
    private val downloads get() = (application as ShioriApplication).container.downloads as? BackgroundDownloads
    private val JobParameters.host get() = if (jobId == DownloadScheduler.TRANSFER_JOB) Host.TRANSFER_JOB else Host.RESUME_JOB

    override fun onStartJob(params: JobParameters): Boolean {
        val downloads = downloads ?: return false
        if (params.host == Host.TRANSFER_JOB && Build.VERSION.SDK_INT >= 34) {
            val notification = DownloadNotifications(this).progress(downloads.items.value)
            setNotification(params, DownloadNotifications.PROGRESS_ID, notification, JOB_END_NOTIFICATION_POLICY_REMOVE)
        } else if (DownloadService.isRunning || downloads.isHosted(Host.TRANSFER_JOB)) {
            // The safety net is not needed; look again later.
            jobFinished(params, true)
            return true
        }
        downloads.attach(params.host)
        return true
    }

    // Asked for while work is left; the scheduler cancels the job when there is none.
    override fun onStopJob(params: JobParameters): Boolean {
        downloads?.detach(params.host)
        return true
    }
}
