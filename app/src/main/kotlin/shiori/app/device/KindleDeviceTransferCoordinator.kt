package shiori.app.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shiori.app.ui.ExportJobUiState
import shiori.app.ui.ExportUiStatus
import shiori.app.ui.KindleCopyStatus
import shiori.app.ui.KindleCopyUiState
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/** Owns cancellable device detection and explicit transfers for completed export jobs. */
internal class KindleDeviceTransferCoordinator(
    private val scope: CoroutineScope,
    private val detector: KindleDeviceDetector = KindleDeviceDetector(),
    private val copier: KindleCopier = KindleCopier(),
    private val onDeviceStatus: (KindleDeviceStatus) -> Unit,
    private val onCopyState: (String, KindleCopyUiState?) -> Unit,
    heldSessionFactory: ((KindleDeviceStatus) -> Unit) -> HeldMtpSession? = { onStatus ->
        LibMtp.load()?.let { native ->
            HeldMtpSession(native, { HeldMtpSession.amazonDeviceOnUsb() }, onStatus, massStorage = { detector.findMassStorageDevice() })
        }
    },
) {
    private val lifecycleLock = Any()
    /** When libmtp loads in-process, one held session replaces the short-lived CLI checks. */
    private val heldSession: HeldMtpSession? = heldSessionFactory(onDeviceStatus)?.also(HeldMtpSession::start)
    private val copyJobs = ConcurrentHashMap<String, Job>()
    private val forgottenJobs = ConcurrentHashMap.newKeySet<String>()
    private var detectionJob: Job? = null

    /** Background polling; a held session watches the bus itself, so this only drives the CLI fallback. */
    fun refresh() {
        if (heldSession != null) return
        val runner = synchronized(lifecycleLock) {
            if (copyJobs.values.any { !it.isCompleted }) return
            if (detectionJob?.isCompleted == false) return

            lateinit var launched: Job
            launched = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val status = withContext(Dispatchers.IO) { detector.detect() }
                    onDeviceStatus(status)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    onDeviceStatus(
                        KindleDeviceStatus.Unavailable(
                            "Could not check for a Kindle over USB: ${error.message ?: "device detection failed"}",
                        ),
                    )
                } finally {
                    synchronized(lifecycleLock) {
                        if (detectionJob === launched) detectionJob = null
                    }
                }
            }
            detectionJob = launched
            launched
        }
        runner.start()
    }

    fun copy(job: ExportJobUiState, deviceStatus: KindleDeviceStatus) {
        if (job.status != ExportUiStatus.COMPLETE) return
        val azw3Files = job.files.filter { it.name.endsWith(".azw3", ignoreCase = true) }
        if (azw3Files.isEmpty()) return

        lateinit var runner: Job
        synchronized(lifecycleLock) {
            if (copyJobs[job.id]?.isCompleted == false) return
            forgottenJobs.remove(job.id)
            runner = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    publishCopyState(
                        job.id,
                        KindleCopyUiState(status = KindleCopyStatus.COPYING, totalFiles = azw3Files.size),
                    )
                    val detectionToDrain = synchronized(lifecycleLock) {
                        detectionJob?.also(Job::cancel)
                    }
                    detectionToDrain?.cancelAndJoin()

                    val device = (deviceStatus as? KindleDeviceStatus.Connected)?.device
                        ?: heldSession?.let { throw KindleCopyException(HeldMtpSession.NOT_CONNECTED_MESSAGE) }
                        ?: withContext(Dispatchers.IO) {
                            detector.detect().also(onDeviceStatus)
                        }.let { refreshedStatus ->
                            (refreshedStatus as? KindleDeviceStatus.Connected)?.device
                                ?: throw KindleCopyException(
                                    (refreshedStatus as? KindleDeviceStatus.Unavailable)?.helpText
                                        ?: "No Kindle detected. Connect a Kindle over USB and retry.",
                                )
                        }
                    val directory = Path.of(job.outputDirectory)
                    val files = azw3Files.map { directory.resolve(it.name) }
                    copier.copy(device, files) { progress ->
                        publishCopyState(
                            job.id,
                            KindleCopyUiState(
                                status = KindleCopyStatus.COPYING,
                                completedFiles = progress.completedFiles,
                                totalFiles = progress.totalFiles,
                                currentFileName = progress.currentFileName,
                                fileProgress = progress.fileProgress,
                            ),
                        )
                    }
                    publishCopyState(
                        job.id,
                        KindleCopyUiState(
                            status = KindleCopyStatus.COMPLETE,
                            completedFiles = azw3Files.size,
                            totalFiles = azw3Files.size,
                        ),
                    )
                } catch (cancelled: CancellationException) {
                    publishCopyState(job.id, KindleCopyUiState(KindleCopyStatus.CANCELLED, totalFiles = azw3Files.size))
                    throw cancelled
                } catch (error: Exception) {
                    publishCopyState(
                        job.id,
                        KindleCopyUiState(
                            status = KindleCopyStatus.FAILED,
                            totalFiles = azw3Files.size,
                            error = error.message ?: "Could not copy the finished export to Kindle.",
                        ),
                    )
                } finally {
                    synchronized(lifecycleLock) {
                        copyJobs.remove(job.id, runner)
                    }
                }
            }
            copyJobs[job.id] = runner
        }
        runner.start()
    }

    /** "Check again": allows one more open attempt after a failure. */
    fun retryConnection() {
        heldSession?.retry() ?: refresh()
    }

    /** Releases the held session so the Kindle leaves "Connected to computer". */
    fun eject() {
        heldSession?.eject()
    }

    fun cancel(jobId: String) {
        copyJobs[jobId]?.cancel()
    }

    fun forget(jobId: String) {
        forgottenJobs.add(jobId)
        copyJobs.remove(jobId)?.cancel()
        onCopyState(jobId, null)
    }

    private fun publishCopyState(jobId: String, state: KindleCopyUiState) {
        if (jobId !in forgottenJobs) onCopyState(jobId, state)
    }

    fun close() {
        synchronized(lifecycleLock) {
            detectionJob?.cancel()
            detectionJob = null
            copyJobs.values.forEach(Job::cancel)
            copyJobs.clear()
        }
        heldSession?.close()
    }
}
