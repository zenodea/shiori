package shiori.android.downloads

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shiori.android.covers.isSane
import shiori.android.settings.SettingsStore
import shiori.android.settings.ShioriSettings
import shiori.app.library.DownloadLibrary
import shiori.app.library.DownloadStatus
import shiori.app.library.LibraryBackedEngine
import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.SourcesFacade
import java.io.File

/** What keeps the process alive while it downloads without being on screen. */
internal enum class Host { TRANSFER_JOB, RESUME_JOB, SERVICE }

/** What the queue waits for, as far as hosts and jobs are concerned. */
internal enum class Need { NONE, NETWORK, SPACE }

/**
 * [DownloadsFacade] as shipped: a persisted queue that runs while the app is on screen or a [Host]
 * holds the process. docs/android/DOWNLOADS.md explains which host runs when.
 */
internal class BackgroundDownloads(
    context: Context,
    private val sources: SourcesFacade,
    private val store: DownloadLibrary,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    queueFile: QueueFile,
    network: StateFlow<NetworkState> = NetworkMonitor(context).state,
    checkImage: (ByteArray) -> Unit = ::checkPageImage,
) : DownloadsFacade {
    private val reader = LibraryBackedEngine(sources, store)
    private val scheduler = DownloadScheduler(context.applicationContext)
    private val hosts = MutableStateFlow(emptySet<Host>())
    internal val screen = ScreenWatcher(context.applicationContext as Application)

    private val gate: StateFlow<Gate> = combine(network, settings.settings, hosts, screen.visible, ::gateOf)
        .stateIn(scope, SharingStarted.Eagerly, Gate(open = false))

    private val queue = DownloadQueue(
        sources, store, gate, scope, queueFile.read(), checkImage, CheckMarks(File(context.noBackupFilesDir, "download-checks")),
        freeSpace = { freeSpace(store.root.toFile()) },
        now = SystemClock::elapsedRealtime,
    )

    override val library: StateFlow<LibraryState> = store.state
    override val items: StateFlow<List<DownloadItem>> = combine(queue.entries, gate) { entries, gate -> entries.toItems(gate) }
        .stateIn(scope, SharingStarted.Eagerly, queue.entries.value.toItems(gate.value))

    init {
        val notifications = DownloadNotifications(context.applicationContext)
        scope.launch(Dispatchers.IO) {
            queue.entries.map { it.toStored() }.distinctUntilChanged().collectLatest { entries ->
                // On a full disk too, what was cancelled must not come back in the next process.
                while (!queueFile.write(entries)) delay(WRITE_AGAIN_MS)
            }
        }
        scope.launch(Dispatchers.Main) {
            combine(queue.entries.map { it.need() }, settings.settings, screen.visible, network, screen.resumes) { need, set, visible, net, resumes ->
                set?.let { Plan(need, it.downloadOnWifiOnly, visible, net.allowed(it.downloadOnWifiOnly), resumes, screen.isStoppedByUser) }
            }.distinctUntilChanged().collect { plan -> plan?.let(scheduler::apply) }
        }
        scope.launch { notifications.showProgress(queue.entries, gate, hosts) }
        scope.launch { notifications.showResults(queue.entries, screen.visible) }
    }

    override fun enqueue(manga: Manga, chapters: List<Chapter>) {
        queue.enqueue(manga, chapters)
        screen.askForNotifications()
    }

    override fun cancel(itemId: String) = queue.cancel(itemId)
    override fun cancelChapters(manga: Manga, chapterIds: Collection<String>) = queue.cancelChapters(manga, chapterIds)
    override fun retry(itemId: String) = queue.retry(itemId)
    override fun dismiss(itemId: String) = queue.dismiss(itemId)
    override fun dismissFinished() = queue.dismissFinished()

    fun cancelAll() = queue.entries.value.filter { it.isActive }.forEach { queue.cancel(it.id) }

    override suspend fun removeChapters(manga: Manga, chapterIds: Collection<String>) {
        withContext(Dispatchers.IO) { store.removeChapters(manga, chapterIds) }
        queue.spaceMayBeFree()
    }

    override suspend fun removeManga(manga: Manga) {
        queue.whileStopped(manga) { withContext(Dispatchers.IO) { store.removeManga(manga) } }
        queue.spaceMayBeFree()
    }

    override suspend fun savedPages(manga: Manga, chapter: Chapter): List<Page>? {
        store.awaitLoaded()
        return withContext(Dispatchers.IO) { store.localPages(manga, chapter) }
    }

    override suspend fun readSavedPage(page: Page): ByteArray = reader.fetchPageImage(page)

    /** False when nothing may run: the user stopped the app and has not opened it since. */
    fun attach(host: Host): Boolean {
        if (screen.isStoppedByUser) return false
        hosts.update { it + host }
        if (host != Host.RESUME_JOB) return true
        scope.launch(Dispatchers.Main) {
            queue.spaceMayBeFree()
            delay(SPACE_CHECK_MS)
            if (queue.entries.value.need() == Need.SPACE) scheduler.checkSpaceLater(settings.settings.value?.downloadOnWifiOnly != false)
        }
        return true
    }

    fun detach(host: Host) = hosts.update { it - host }

    fun isHosted(host: Host): Boolean = host in hosts.value

    fun renewSafetyNet(wifiOnly: Boolean) = scheduler.renewSafetyNet(wifiOnly)

    private companion object {
        const val SPACE_CHECK_MS = 10_000L
        const val WRITE_AGAIN_MS = 30_000L
    }
}

/** App-private storage only, so no storage permission is needed. */
fun createDownloads(context: Context, sources: SourcesFacade, settings: SettingsStore, scope: CoroutineScope): DownloadsFacade {
    val library = DownloadLibrary(File(context.filesDir, "downloads").toPath(), ownsRoot = true, acceptsCover = ::isSane)
    return BackgroundDownloads(context, sources, library, settings, scope, QueueFile(File(context.noBackupFilesDir, "download-queue.json")))
}

// Other apps' caches are not counted as free: plain writes do not make the system clear them.
@SuppressLint("UsableSpace")
private fun freeSpace(root: File): Long = (if (root.exists()) root else root.absoluteFile.parentFile!!).usableSpace

internal fun gateOf(network: NetworkState, settings: ShioriSettings?, hosts: Set<Host>, visible: Boolean): Gate = when {
    settings == null -> Gate(open = false)
    !network.allowed(settings.downloadOnWifiOnly) -> Gate(open = false, if (settings.downloadOnWifiOnly) WaitReason.WIFI else WaitReason.NETWORK)
    else -> Gate(open = visible || hosts.isNotEmpty())
}

internal fun NetworkState.allowed(wifiOnly: Boolean): Boolean =
    this == NetworkState.UNMETERED || (this == NetworkState.METERED && !wifiOnly)

internal fun List<QueueEntry>.need(): Need {
    // Only the first of each source can run; the ones behind it wait for whatever it waits for.
    val next = firstOfSources()
    return when {
        next.isEmpty() -> Need.NONE
        next.all { it.waitingForSpace } -> Need.SPACE
        else -> Need.NETWORK
    }
}

private fun List<QueueEntry>.firstOfSources() = filter { it.isActive }.distinctBy { it.manga.sourceId }

internal fun List<QueueEntry>.toItems(gate: Gate): List<DownloadItem> {
    val full = firstOfSources().filter { it.waitingForSpace }.map { it.manga.sourceId }
    return map { it.toItem(gate, it.manga.sourceId in full) }
}

private fun QueueEntry.toItem(gate: Gate, waitsForSpace: Boolean): DownloadItem {
    val waitingFor = if (!isActive) null else if (waitsForSpace) WaitReason.STORAGE else gate.reason
    val runs = status == DownloadStatus.RUNNING && gate.open && !waitingForSpace
    val chapterPart = if (pageCount > 0) pagesDone.toFloat() / pageCount else 0f
    return DownloadItem(
        id = id,
        manga = manga,
        status = if (isActive && !runs) DownloadStatus.QUEUED else status,
        chapterTotal = total,
        chaptersDone = done,
        progress = if (total > 0) ((done + if (isActive) chapterPart else 0f) / total).coerceIn(0f, 1f) else 0f,
        currentChapterId = currentChapterId.takeIf { runs },
        currentChapterPercent = if (runs) (chapterPart * 100).toInt() else 0,
        queuedChapterIds = if (!isActive) emptySet() else pending.mapTo(LinkedHashSet()) { it.id }.apply { if (runs) remove(currentChapterId) },
        waitingFor = waitingFor,
        error = error.takeIf { status == DownloadStatus.FAILED },
        savedChapterIds = saved,
        browserCheck = browserCheck.takeIf { status == DownloadStatus.FAILED },
    )
}
