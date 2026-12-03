package shiori.android.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import shiori.android.MainActivity
import shiori.android.R
import shiori.android.ShioriApplication
import shiori.app.library.DownloadStatus

/** Without the permission the system shows none of these; nothing else depends on them. */
internal class DownloadNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val text = context.resources

    init {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(PROGRESS, text.getString(R.string.downloads_channel_progress), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) },
                NotificationChannel(RESULTS, text.getString(R.string.downloads_channel_results), NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    /** Keeps the progress notification current while a host runs, at most once a second. */
    suspend fun showProgress(entries: Flow<List<QueueEntry>>, gate: Flow<Gate>, hosts: Flow<Set<Host>>) {
        combine(entries, gate, hosts) { list, open, host ->
            val active = list.filter { it.isActive }
            if (host.isEmpty() || active.isEmpty()) null else Pair(active.map { it.toItem(open) }, Host.RESUME_JOB !in host)
        }.distinctUntilChanged().conflate().collect { shown ->
            if (shown == null) {
                manager.cancel(PROGRESS_ID)
            } else {
                manager.notify(PROGRESS_ID, progress(shown.first, ongoing = shown.second))
                delay(UPDATE_MS)
            }
        }
    }

    /** Says what finished or failed. What finishes on screen needs no notification. */
    suspend fun showResults(entries: Flow<List<QueueEntry>>, visible: StateFlow<Boolean>) {
        var before = emptyMap<String, QueueEntry>()
        entries.collect { list ->
            val now = list.associateBy { it.id }
            now.values.forEach { entry ->
                val was = before[entry.id]
                when {
                    entry.isActive -> if (was?.isActive == false) manager.cancel(entry.id, RESULT_ID)
                    was?.isActive != true -> Unit
                    entry.status == DownloadStatus.FAILED -> manager.notify(entry.id, RESULT_ID, failed(entry))
                    entry.status == DownloadStatus.COMPLETE && !visible.value -> manager.notify(entry.id, RESULT_ID, finished(entry))
                }
            }
            (before.keys - now.keys).forEach { manager.cancel(it, RESULT_ID) }
            before = now
        }
    }

    fun progress(items: List<DownloadItem>, ongoing: Boolean = true): Notification {
        val active = items.filter { it.isActive }
        val only = active.singleOrNull()
        val total = active.sumOf { it.chapterTotal }
        val done = active.sumOf { it.chaptersDone }
        val detail = when {
            active.isEmpty() -> null
            active.all { it.waitingFor == WaitReason.WIFI } -> text.getString(R.string.downloads_waiting_wifi)
            active.all { it.waitingFor == WaitReason.NETWORK } -> text.getString(R.string.downloads_waiting_network)
            only != null -> text.getString(R.string.downloads_chapter_of, (done + 1).coerceAtMost(total), total)
            else -> text.getQuantityString(R.plurals.downloads_chapters_of, total, done, total)
        }
        val builder = builder(PROGRESS)
            .setContentTitle(
                only?.manga?.title ?: if (active.isEmpty()) text.getString(R.string.downloads_channel_progress)
                else text.getQuantityString(R.plurals.downloads_saving, active.size, active.size),
            )
            .setContentText(detail)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setProgress(1000, if (total == 0) 0 else (active.sumOf { it.progress.toDouble() * it.chapterTotal } / total * 1000).toInt(), total == 0)
            // Shown at once: the user just asked for it.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        // Nobody removes it if the process dies in a plain job.
        if (!ongoing) builder.setTimeoutAfter(STALE_MS)
        if (active.isNotEmpty()) {
            val label = text.getString(if (only != null) R.string.downloads_cancel else R.string.downloads_cancel_all)
            builder.addAction(0, label, DownloadActions.cancel(context, only?.id))
        }
        return builder.build()
    }

    private fun finished(entry: QueueEntry): Notification = builder(RESULTS)
        .setContentTitle(entry.manga.title)
        .setContentText(text.getQuantityString(R.plurals.downloads_finished, entry.done, entry.done))
        .setAutoCancel(true)
        .build()

    private fun failed(entry: QueueEntry): Notification {
        val sentence = listOfNotNull(
            text.getQuantityString(R.plurals.downloads_failed, entry.total - entry.done, entry.total - entry.done), entry.error,
        ).joinToString(" ")
        return builder(RESULTS)
            .setContentTitle(entry.manga.title)
            .setContentText(sentence)
            .setStyle(NotificationCompat.BigTextStyle().bigText(sentence))
            .setAutoCancel(true)
            .build()
    }

    private fun builder(channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification_download)
        .setColor(context.getColor(R.color.ic_launcher_background))
        .setContentIntent(
            PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )

    companion object {
        const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private const val PROGRESS = "downloads"
        private const val RESULTS = "download_results"
        private const val UPDATE_MS = 1_000L
        private const val STALE_MS = 15 * 60_000L
    }
}

/** The notification's cancel button. */
class DownloadActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val downloads = (context.applicationContext as ShioriApplication).container.downloads as? BackgroundDownloads ?: return
        val id = intent.getStringExtra(ITEM)
        if (id != null) downloads.cancel(id) else downloads.cancelAll()
    }

    internal companion object {
        private const val ITEM = "item"

        /** Cancels one item, or everything when [itemId] is null. */
        fun cancel(context: Context, itemId: String?): PendingIntent = PendingIntent.getBroadcast(
            context, if (itemId == null) 1 else 0, Intent(context, DownloadActions::class.java).putExtra(ITEM, itemId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
