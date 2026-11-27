package shiori.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import shiori.app.ui.ExportJobFile
import shiori.app.ui.ExportJobUiState
import shiori.app.ui.ExportUiStatus
import shiori.core.ExportPlan
import shiori.core.ExportRequest
import shiori.core.Exporter
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

/** Session-only queue for independent export snapshots. */
internal class ExportJobManager(
    private val scope: CoroutineScope,
    private val exporter: Exporter,
    maxConcurrent: Int = MAX_CONCURRENT_EXPORT_JOBS,
    /** Called with a job's stored request once the job is dismissed and can no longer be retried. */
    private val onRequestDropped: (ExportRequest) -> Unit = {},
) {
    private val semaphore = Semaphore(maxConcurrent)
    private val runners = ConcurrentHashMap<String, Job>()
    private val requests = ConcurrentHashMap<String, ExportRequest>()
    private val retryPreflights = ConcurrentHashMap<String, Job>()
    private val _jobs = MutableStateFlow<List<ExportJobUiState>>(emptyList())
    val jobs: StateFlow<List<ExportJobUiState>> = _jobs.asStateFlow()

    init {
        require(maxConcurrent > 0) { "maxConcurrent must be greater than zero" }
    }

    /** [onStored] gets the request instance the exporter will receive, on the first run and on every retry. */
    fun enqueue(original: ExportRequest, onStored: (ExportRequest) -> Unit = {}): ExportJobUiState {
        val request = original.copy(chapters = original.chapters.toList())
        onStored(request)
        val id = UUID.randomUUID().toString()
        val parts = ExportPlan.planParts(request.chapters, request.chaptersPerFile, request.appearance.firstPartNumber)
        val queued = ExportJobUiState(
            id = id,
            mangaId = request.manga.id,
            mangaTitle = request.bookTitle,
            coverUrl = request.manga.coverUrl,
            route = request.route,
            status = ExportUiStatus.QUEUED,
            outputDirectory = request.outputDirectory.toString(),
            partIndex = 1,
            partCount = parts.size,
            parts = parts,
            message = "Queued",
        )
        requests[id] = request
        _jobs.update { it + queued }
        val runner = scope.launch(start = CoroutineStart.LAZY) { runExport(id, request) }
        runners[id] = runner
        runner.start()
        return queued
    }

    fun requestForRetry(jobId: String): ExportRequest? =
        requests[jobId]?.takeIf { _jobs.value.any { job -> job.id == jobId && job.status == ExportUiStatus.FAILED } }

    /** Each failed job waits independently; another export's Calibre probe cannot drop its retry. */
    fun retryAfterPreflight(jobId: String, preflight: suspend (ExportRequest) -> String?) {
        val request = requestForRetry(jobId) ?: return
        val pending = retryPreflights.compute(jobId) { _, existing ->
            existing?.takeUnless { it.isCompleted } ?: scope.launch(start = CoroutineStart.LAZY) {
                retry(jobId, preflight(request))
            }
        } ?: return
        pending.invokeOnCompletion { retryPreflights.remove(jobId, pending) }
        pending.start()
    }

    /** Replace the failed row in place while using the existing concurrency gate and snapshot. */
    @Synchronized
    fun retry(jobId: String, preflightError: String? = null): Boolean {
        val request = requestForRetry(jobId) ?: return false
        if (preflightError != null) {
            updateJob(jobId) { it.copy(error = preflightError) }
            return false
        }
        updateJob(jobId) { it.copy(status = ExportUiStatus.QUEUED, completedPages = 0, totalPages = 0, chapterPageCounts = emptyMap(), partIndex = 1, files = emptyList(), warnings = emptyList(), error = null, message = "Queued") }
        val runner = scope.launch(start = CoroutineStart.LAZY) { runExport(jobId, request) }
        runners[jobId] = runner
        runner.start()
        return true
    }

    fun cancel(jobId: String) {
        runners[jobId]?.cancel()
    }

    @Synchronized
    fun dismiss(jobId: String) {
        val status = _jobs.value.firstOrNull { it.id == jobId }?.status ?: return
        if (status in ACTIVE_EXPORT_STATUSES) return
        _jobs.update { jobs -> jobs.filterNot { it.id == jobId } }
        requests.remove(jobId)?.let(onRequestDropped)
        retryPreflights.remove(jobId)?.cancel()
    }

    suspend fun cancelAllAndJoin() {
        val pendingPreflights = retryPreflights.values.toList()
        pendingPreflights.forEach(Job::cancel)
        pendingPreflights.joinAll()
        val currentRunners = runners.values.toList()
        currentRunners.forEach(Job::cancel)
        currentRunners.joinAll()
    }

    private suspend fun runExport(jobId: String, request: ExportRequest) {
        try {
            semaphore.withPermit {
                updateJob(jobId) { it.copy(status = ExportUiStatus.RUNNING, message = "Starting export…") }
                val result = exporter.export(request) { progress ->
                    val progressChapterId = progress.chapterId
                    val progressPageCount = progress.pageCount
                    updateJob(jobId) { job ->
                        job.copy(
                            status = ExportUiStatus.RUNNING,
                            partIndex = progress.partIndex ?: job.partIndex,
                            partCount = progress.partCount ?: job.partCount,
                            completedPages = maxOf(job.completedPages, progress.completed),
                            totalPages = maxOf(job.totalPages, progress.total),
                            chapterPageCounts = if (progressChapterId != null && progressPageCount != null) {
                                job.chapterPageCounts + (progressChapterId to progressPageCount)
                            } else job.chapterPageCounts,
                            message = progress.message,
                        )
                    }
                }
                updateJob(jobId) { job ->
                    job.copy(
                        status = ExportUiStatus.COMPLETE,
                        completedPages = maxOf(job.completedPages, job.totalPages),
                        message = "Export complete",
                        files = result.writtenFiles.map { file -> ExportJobFile(file.path.fileName.toString(), file.sizeBytes) },
                        warnings = result.warnings.map { it.message },
                        error = null,
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            updateJob(jobId) { it.copy(status = ExportUiStatus.CANCELLED, message = "Export cancelled", error = null) }
            throw cancelled
        } catch (error: Throwable) {
            updateJob(jobId) {
                it.copy(status = ExportUiStatus.FAILED, message = null, error = error.message ?: "The export failed.")
            }
        } finally {
            runners.remove(jobId, coroutineContext.job)
        }
    }

    private fun updateJob(jobId: String, transform: (ExportJobUiState) -> ExportJobUiState) {
        _jobs.update { jobs -> jobs.map { job -> if (job.id == jobId) transform(job) else job } }
    }
}

internal const val MAX_CONCURRENT_EXPORT_JOBS = 2

private val ACTIVE_EXPORT_STATUSES = setOf(ExportUiStatus.QUEUED, ExportUiStatus.RUNNING)
