package shiori.app.fake

import androidx.compose.ui.graphics.toComposeImageBitmap

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import shiori.app.DownloadsController
import shiori.app.ExportJobManager
import shiori.app.library.DownloadLibrary
import shiori.app.library.desktopDownloadLibrary
import shiori.app.ui.reader.ReaderSource
import shiori.app.device.KindleDevice
import shiori.app.device.HeldMtpSession
import shiori.app.device.KindleDeviceStatus
import shiori.app.ui.BrowseMode
import shiori.app.ui.ExportJobUiState
import shiori.app.ui.ExportUiStatus
import shiori.app.ui.KindleCopyStatus
import shiori.app.ui.KindleCopyUiState
import shiori.app.ui.ExtensionItem
import shiori.app.ui.ExtensionStatus
import shiori.app.ui.RepositoryItem
import shiori.app.ui.WorkbenchError
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchUiState
import shiori.core.Chapter
import shiori.core.ExportPlan
import shiori.core.ExportProgress
import shiori.core.ExportRequest
import shiori.core.ExportResult
import shiori.core.ExportedFile
import shiori.core.Exporter
import shiori.core.ExportRoute
import shiori.core.KindlePresets
import shiori.core.Manga
import shiori.core.Source
import shiori.engine.EngineState
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class FakeWorkbenchStateHolder(
    private val engine: FakeMangaSourceEngine = FakeMangaSourceEngine(),
    /** The demo saves its placeholder pages to a throwaway folder, never to the real library. */
    library: DownloadLibrary? = null,
) : shiori.app.WorkbenchController {
    /** The throwaway library folder, when this holder made it; [close] deletes it. */
    private val ownedLibraryDirectory: Path? = if (library == null) java.nio.file.Files.createTempDirectory("shiori-demo-library") else null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val demoExporter = object : Exporter {
        override suspend fun export(request: ExportRequest, progress: (ExportProgress) -> Unit): ExportResult {
            val parts = ExportPlan.planParts(request.chapters, request.chaptersPerFile, request.appearance.firstPartNumber)
            val pagesPerPart = 12
            val totalPages = parts.size * pagesPerPart
            var completed = 0
            parts.forEachIndexed { partIndex, part ->
                val chapter = part.chapters.firstOrNull()
                repeat(pagesPerPart) { pageIndex ->
                    delay(90)
                    completed++
                    progress(ExportProgress(
                        completed = completed,
                        total = totalPages,
                        message = "Processing ${chapter?.name ?: part.label}, page ${pageIndex + 1}/$pagesPerPart",
                        phase = "processing",
                        partIndex = partIndex + 1,
                        partCount = parts.size,
                        chapterName = chapter?.name,
                        page = pageIndex + 1,
                        pageCount = pagesPerPart,
                        chapterId = chapter?.id,
                    ))
                }
            }
            val extension = if (request.route == ExportRoute.SEND_TO_KINDLE) "epub" else "azw3"
            val written = parts.mapIndexed { index, part ->
                ExportedFile(request.outputDirectory.resolve("${shiori.export.FileNameFormatter.baseName(request.bookTitle, index + 1, part.chapters, request.chapters)}.$extension"), 8L * 1024 * 1024)
            }
            return ExportResult(written.map(ExportedFile::path), writtenFiles = written)
        }
    }
    private val initialSources = engine.sources()
    private val initialRepositories = initialSources.map { source ->
        RepositoryItem(
            id = "repo-${source.id}",
            name = "${source.name} repository",
            url = "https://extensions.example/${source.id}.json",
            sourceId = source.id,
        )
    }
    private val initialExtensions = initialSources.map { source ->
        ExtensionItem(
            id = "ext-${source.id}",
            name = source.name,
            language = source.lang,
            repositoryId = "repo-${source.id}",
            sourceId = source.id,
            status = if (source.id == "mangafox") ExtensionStatus.UPDATE_AVAILABLE else ExtensionStatus.INSTALLED,
        )
    }

    private val _state = MutableStateFlow(
        WorkbenchUiState(
            repositories = initialRepositories,
            extensions = initialExtensions,
            engineState = EngineState.Ready("fake://local"),
            isFakeMode = true,
        ),
    )
    private val demoCoverBitmaps = ConcurrentHashMap<String, androidx.compose.ui.graphics.ImageBitmap>()
    override val state: StateFlow<WorkbenchUiState> = _state.asStateFlow()
    private val appearanceController: shiori.app.ExportAppearanceController = shiori.app.ExportAppearanceController(scope, _state, engine, ::demoCoverBytes)
    private val downloadsController: DownloadsController = DownloadsController(
        scope = scope,
        state = _state,
        engine = engine,
        library = library ?: desktopDownloadLibrary(ownedLibraryDirectory!!),
        onOpenManga = {
            appearanceController.close()
            _state.update { it.copy(appearance = shiori.core.ExportAppearance()) }
            searchJob?.cancel()
            requestJob?.cancel()
        },
        openFolders = false,
        demoPage = ::demoCoverBytes,
    )
    override val readerSource: ReaderSource? get() = downloadsController.readerSource
    private val exportJobManager = ExportJobManager(scope, downloadsController.libraryAware(demoExporter), onRequestDropped = downloadsController::forgetKeepChoice)

    private var requestJob: Job? = null
    private var searchJob: Job? = null
    private var closeAfterExportsJob: Job? = null
    private val demoKindleCopyJobs = ConcurrentHashMap<String, Job>()

    init {
        scope.launch {
            exportJobManager.jobs.collect { jobs ->
                _state.update { current ->
                    val updated = current.copy(exportJobs = jobs)
                    current.activeExportJobId?.let { id -> jobs.firstOrNull { it.id == id } }
                        ?.takeIf { current.showExportProgress }
                        ?.let { updated.withExportJob(it) }
                        ?: updated
                }
            }
        }
        onEvent(WorkbenchEvent.Refresh)
    }

    override fun onEvent(event: WorkbenchEvent) {
        when (event) {
            WorkbenchEvent.Refresh -> refreshSourcesAndOpenSample()
            is WorkbenchEvent.SelectSource -> selectSource(event.sourceId)
            is WorkbenchEvent.SearchChanged -> updateSearch(event.query)
            WorkbenchEvent.SubmitSearch -> {
                downloadsController.showBrowse()
                loadBrowse(page = 0)
            }
            is WorkbenchEvent.SetBrowseMode -> {
                _state.update { it.copy(browseMode = event.mode, selectedManga = if (it.openedSavedMangaId != null) it.selectedManga else null, resultPage = 0) }
                loadBrowse(page = 0)
            }
            WorkbenchEvent.LoadMore -> loadBrowse(page = _state.value.resultPage + 1, append = true)
            is WorkbenchEvent.LoadRemoteImage -> if (event.imageUrl.startsWith("fake://cover/")) {
                val bitmap = demoCoverBitmaps.getOrPut(event.imageUrl.removePrefix("fake://cover/").substringBefore('/')) {
                    org.jetbrains.skia.Image.makeFromEncoded(demoCoverBytesForUrl(event.imageUrl)).toComposeImageBitmap()
                }
                _state.update { it.copy(remoteImages = it.remoteImages + (event.imageUrl to bitmap)) }
            } else {
                demoSourceIconBytes(event.imageUrl)?.let { bytes ->
                    val bitmap = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                    _state.update { it.copy(remoteImages = it.remoteImages + (event.imageUrl to bitmap)) }
                }
            }
            is WorkbenchEvent.ReleaseRemoteImage,
            is WorkbenchEvent.LoadMangaMetadata, is WorkbenchEvent.ReleaseMangaMetadata,
            is WorkbenchEvent.ReleaseMangaChapterCount -> Unit
            is WorkbenchEvent.LoadMangaChapterCount -> scope.launch {
                val count = engine.chapters(event.mangaId).size
                _state.update { it.copy(mangaChapterCounts = it.mangaChapterCounts + (event.mangaId to count)) }
            }
            is WorkbenchEvent.OpenManga -> openManga(event.mangaId)
            WorkbenchEvent.BackToBrowse -> {
                _state.update { it.copy(selectedManga = null, chapters = emptyList(), selectedChapterIds = emptySet(), loadingMangaId = null, isLoading = false) }
                if (_state.value.mangaResults.isEmpty()) loadBrowse(page = 0)
            }
            is WorkbenchEvent.ToggleChapter -> _state.update { current ->
                val updated = current.selectedChapterIds.toMutableSet()
                if (!updated.add(event.chapterId)) updated.remove(event.chapterId)
                current.copy(selectedChapterIds = updated)
            }
            WorkbenchEvent.SelectAll -> _state.update { it.copy(selectedChapterIds = it.chapters.map(Chapter::id).toSet()) }
            WorkbenchEvent.SelectNone -> _state.update { it.copy(selectedChapterIds = emptySet()) }
            WorkbenchEvent.OpenRangeDialog -> _state.update { it.copy(showRangeDialog = true) }
            WorkbenchEvent.CloseRangeDialog -> _state.update { it.copy(showRangeDialog = false) }
            is WorkbenchEvent.RangeFromChanged -> _state.update { it.copy(rangeFrom = event.value) }
            is WorkbenchEvent.RangeToChanged -> _state.update { it.copy(rangeTo = event.value) }
            WorkbenchEvent.ApplyRange -> applyRange()
            WorkbenchEvent.ToggleSort -> _state.update { it.copy(sortAscending = !it.sortAscending) }
            is WorkbenchEvent.SetChaptersPerFile -> _state.update { it.copy(chaptersPerFile = event.value.coerceAtLeast(1)) }
            is WorkbenchEvent.SetCropPageMargins -> _state.update { it.copy(cropPageMargins = event.enabled) }
            is WorkbenchEvent.SetRoute -> _state.update { it.copy(route = event.route) }
            is WorkbenchEvent.SetKindleModel -> KindlePresets.all.firstOrNull { it.id == event.modelId }?.let { model ->
                _state.update { it.copy(kindleModel = model) }
            }
            WorkbenchEvent.OpenRepositoryManager -> _state.update {
                it.copy(showRepositoryManager = true, showSettings = false)
            }
            WorkbenchEvent.CloseRepositoryManager -> _state.update { it.copy(showRepositoryManager = false) }
            is WorkbenchEvent.RepositoryUrlChanged -> _state.update { it.copy(repositoryUrlDraft = event.value) }
            WorkbenchEvent.AddRepository -> _state.update { it.copy(showRepositoryTrustWarning = true) }
            WorkbenchEvent.ConfirmAddRepository -> {
                _state.update { it.copy(showRepositoryTrustWarning = false) }
                addRepository()
            }
            WorkbenchEvent.CancelAddRepository -> _state.update { it.copy(showRepositoryTrustWarning = false) }
            is WorkbenchEvent.RemoveRepository -> removeRepository(event.repositoryId)
            is WorkbenchEvent.SetLanguageFilter -> _state.update { it.copy(languageFilter = event.language) }
            is WorkbenchEvent.ExtensionSearchChanged -> _state.update { it.copy(extensionSearchQuery = event.query) }
            is WorkbenchEvent.SetExtensionStatus -> setExtensionStatus(event.extensionId, event.status)
            WorkbenchEvent.OpenExportAppearance -> appearanceController.open()
            WorkbenchEvent.CloseExportAppearance -> appearanceController.close()
            is WorkbenchEvent.SetExportAppearance -> _state.update { it.copy(appearance = event.appearance) }
            is WorkbenchEvent.LoadExportCover -> appearanceController.load(event.chapterId, event.force)
            WorkbenchEvent.OpenPreview -> _state.update { it.copy(showPreview = true, previewPageIndex = 0) }
            WorkbenchEvent.ClosePreview -> _state.update { it.copy(showPreview = false) }
            is WorkbenchEvent.MovePreviewPage -> _state.update {
                it.copy(previewPageIndex = (it.previewPageIndex + event.delta).coerceIn(0, PREVIEW_PAGE_COUNT - 1))
            }
            WorkbenchEvent.ChooseOutputFolder -> _state.update { it.copy(outputDirectory = "~/Documents/Shiori Exports") }
            WorkbenchEvent.StartExport -> startExport()
            WorkbenchEvent.CancelExport -> _state.value.activeExportJobId?.let(exportJobManager::cancel)
            WorkbenchEvent.RunExportInBackground, WorkbenchEvent.CloseExportProgress -> hideExportProgress()
            WorkbenchEvent.ToggleExportsPopover -> _state.update { it.copy(showExportsPopover = !it.showExportsPopover) }
            WorkbenchEvent.RefreshKindleDevice -> _state.update {
                it.copy(kindleDeviceStatus = KindleDeviceStatus.Connected(KindleDevice.MassStorage("Demo Kindle", Path.of("/demo/Kindle/documents"))))
            }
            WorkbenchEvent.RetryKindleConnection -> onEvent(WorkbenchEvent.RefreshKindleDevice)
            WorkbenchEvent.EjectKindle -> _state.update { it.copy(kindleDeviceStatus = KindleDeviceStatus.Unavailable(HeldMtpSession.EJECTED_MESSAGE)) }
            is WorkbenchEvent.CopyJobToKindle -> startDemoKindleCopy(event.jobId)
            is WorkbenchEvent.CancelKindleCopy -> demoKindleCopyJobs[event.jobId]?.cancel()
            is WorkbenchEvent.OpenExportJobDialog -> openExportJob(event.jobId)
            is WorkbenchEvent.CancelExportJob -> exportJobManager.cancel(event.jobId)
            is WorkbenchEvent.RetryExportJob -> exportJobManager.retry(event.jobId)
            is WorkbenchEvent.DismissExportJob -> {
                exportJobManager.dismiss(event.jobId)
                demoKindleCopyJobs.remove(event.jobId)?.cancel()
                _state.update { it.copy(kindleCopyStates = it.kindleCopyStates - event.jobId) }
                if (_state.value.activeExportJobId == event.jobId) hideExportProgress()
            }
            is WorkbenchEvent.ShowExportJobInFolder -> Unit
            WorkbenchEvent.RequestWindowClose -> {
                val active = downloadsController.hasActiveDownloads ||
                    exportJobManager.jobs.value.any { it.status == ExportUiStatus.QUEUED || it.status == ExportUiStatus.RUNNING }
                _state.update { it.copy(showCloseWithExportsWarning = active, closeWindowRequested = !active) }
            }
            WorkbenchEvent.KeepExportsRunning -> _state.update { it.copy(showCloseWithExportsWarning = false) }
            WorkbenchEvent.CancelExportsAndQuit -> {
                _state.update { it.copy(showCloseWithExportsWarning = false) }
                closeAfterExportsJob = scope.launch {
                    exportJobManager.cancelAllAndJoin()
                    downloadsController.cancelAllAndJoin()
                    _state.update { it.copy(closeWindowRequested = true) }
                }
            }
            WorkbenchEvent.ShowInFolder -> Unit
            WorkbenchEvent.OpenSettings -> _state.update { it.copy(showSettings = true) }
            WorkbenchEvent.CloseSettings -> _state.update { it.copy(showSettings = false) }
            is WorkbenchEvent.SetThemePreference -> _state.update { it.copy(themePreference = event.preference) }
            WorkbenchEvent.Retry -> retry()
            WorkbenchEvent.ToggleSynopsis -> _state.update { it.copy(synopsisExpanded = !it.synopsisExpanded) }
            is WorkbenchEvent.SetSection -> {
                downloadsController.handle(event)
                // Opening a saved manga stops the browse load; start it again when Browse comes back empty.
                val current = _state.value
                if (event.section == shiori.app.ui.AppSection.BROWSE && current.selectedManga == null && current.mangaResults.isEmpty() &&
                    !current.isLoading && requestJob?.isActive != true && searchJob?.isActive != true
                ) {
                    if (current.sources.isEmpty()) refreshSourcesAndOpenSample() else loadBrowse(page = 0)
                }
            }
            is WorkbenchEvent.SetRightPaneMode, WorkbenchEvent.DownloadSelectedChapters,
            is WorkbenchEvent.CancelDownload, is WorkbenchEvent.DismissDownload, is WorkbenchEvent.OpenReader,
            WorkbenchEvent.CloseReader, is WorkbenchEvent.SelectShelfManga, is WorkbenchEvent.OpenSavedManga,
            WorkbenchEvent.CloseSavedManga, is WorkbenchEvent.RemoveSavedManga, is WorkbenchEvent.DownloadMissingChapters,
            is WorkbenchEvent.DownloadChapters, is WorkbenchEvent.ShowMangaFolder -> downloadsController.handle(event)
            is WorkbenchEvent.SetKeepChaptersAfterExport -> _state.update { it.copy(keepChaptersAfterExport = event.enabled) }
            is WorkbenchEvent.SetReaderTwoPages -> _state.update { it.copy(readerTwoPages = event.enabled) }
            is WorkbenchEvent.SetReaderRightToLeft -> _state.update { it.copy(readerRightToLeft = event.enabled) }
            is WorkbenchEvent.SetReaderOwnWindow -> _state.update { it.copy(readerOwnWindow = event.enabled) }
            WorkbenchEvent.ShowDownloadsFolder -> Unit
        }
    }

    override fun close() {
        appearanceController.close()
        requestJob?.cancel()
        searchJob?.cancel()
        exportJobManager.jobs.value.filter { it.status == ExportUiStatus.RUNNING || it.status == ExportUiStatus.QUEUED }
            .forEach { exportJobManager.cancel(it.id) }
        downloadsController.close()
        closeAfterExportsJob?.cancel()
        demoKindleCopyJobs.values.forEach(Job::cancel)
        demoKindleCopyJobs.clear()
        scope.cancel()
        ownedLibraryDirectory?.let { directory ->
            runCatching { directory.toFile().deleteRecursively() }
        }
    }

    private fun refreshSourcesAndOpenSample() {
        requestJob?.cancel()
        requestJob = scope.launch {
            _state.update { it.copy(isLoading = true, isLoadingSource = true, error = null, selectedManga = null) }
            fakeLatency()
            val sources = engine.listSources()
            val selectedSource = sources.firstOrNull()
            _state.update { it.copy(sources = sources, selectedSourceId = selectedSource?.id) }
            if (selectedSource == null) {
                _state.update { it.copy(isLoading = false, isLoadingSource = false, mangaResults = emptyList(), canLoadMore = false) }
                return@launch
            }
            fakeLatency()
            val results = engine.popular(selectedSource.id, page = 0)
            val featured = engine.details(results.firstOrNull()?.id ?: "lanterns")
            val chapters = engine.chapters(featured.id)
            _state.update {
                it.copy(
                    mangaResults = results,
                    browseRevision = it.browseRevision + 1,
                    chapterRevision = it.chapterRevision + 1,
                    resultPage = 0,
                    canLoadMore = results.size == FakeMangaSourceEngine.PAGE_SIZE,
                    selectedManga = featured,
                    chapters = chapters,
                    selectedChapterIds = chapters.take(30).map(Chapter::id).toSet(),
                    isLoading = false,
                    isLoadingSource = false,
                    error = null,
                    synopsisExpanded = false,
                )
            }
        }
    }

    private fun selectSource(sourceId: String) {
        if (_state.value.selectedSourceId == sourceId) return
        _state.update {
            it.copy(
                selectedSourceId = sourceId,
                searchQuery = "",
                selectedManga = null,
                chapters = emptyList(),
                selectedChapterIds = emptySet(),
                loadingMangaId = null,
                mangaResults = emptyList(),
                resultPage = 0,
                browseMode = BrowseMode.POPULAR,
                isLoading = true,
                isLoadingSource = true,
                error = null,
            )
        }
        loadBrowse(page = 0, sourceSwitch = true)
    }

    private fun updateSearch(query: String) {
        downloadsController.showBrowse()
        requestJob?.cancel()
        _state.update { it.copy(searchQuery = query, selectedManga = null, loadingMangaId = null, isLoading = true, isLoadingSource = false, error = null) }
        searchJob?.cancel()
        searchJob = scope.launch {
            delay(250)
            loadBrowse(page = 0)
        }
    }

    private fun loadBrowse(page: Int, append: Boolean = false, sourceSwitch: Boolean = false) {
        requestJob?.cancel()
        val snapshot = _state.value
        val sourceId = snapshot.selectedSourceId
        if (sourceId == null) {
            _state.update { it.copy(mangaResults = emptyList(), isLoading = false, isLoadingSource = false, error = null, canLoadMore = false) }
            return
        }
        _state.update {
            it.copy(isLoading = true, isLoadingSource = sourceSwitch, error = null, selectedManga = if (append || it.openedSavedMangaId != null) it.selectedManga else null, loadingMangaId = null)
        }
        requestJob = scope.launch {
            fakeLatency()
            val query = snapshot.searchQuery.trim()
            var results = if (query.isEmpty()) {
                engine.popular(sourceId, page)
            } else {
                engine.search(sourceId, query, page)
            }
            if (snapshot.browseMode == BrowseMode.LATEST) results = results.reversed()
            _state.update { current ->
                current.copy(
                    mangaResults = if (append) current.mangaResults + results else results,
                    browseRevision = current.browseRevision + if (append) 0 else 1,
                    resultPage = page,
                    canLoadMore = results.size == FakeMangaSourceEngine.PAGE_SIZE,
                    isLoading = false,
                    isLoadingSource = false,
                    error = null,
                )
            }
        }
    }

    private fun openManga(mangaId: String) {
        appearanceController.close()
        _state.update { it.copy(appearance = shiori.core.ExportAppearance()) }
        requestJob?.cancel()
        requestJob = scope.launch {
            _state.update { it.copy(isLoading = true, isLoadingSource = false, loadingMangaId = mangaId, error = null, selectedManga = null, chapters = emptyList()) }
            fakeLatency()
            val manga = engine.details(mangaId)
            val chapters = engine.chapters(mangaId)
            _state.update {
                it.copy(
                    openedSavedMangaId = null,
                    selectedManga = manga,
                    chapters = chapters,
                    chapterRevision = it.chapterRevision + 1,
                    selectedChapterIds = chapters.take(30).map(Chapter::id).toSet(),
                    loadingMangaId = null,
                    isLoading = false,
                    isLoadingSource = false,
                    error = null,
                    synopsisExpanded = false,
                )
            }
        }
    }

    private fun applyRange() {
        val from = _state.value.rangeFrom.toDoubleOrNull()
        val to = _state.value.rangeTo.toDoubleOrNull()
        if (from == null || to == null) return
        val lower = minOf(from, to)
        val upper = maxOf(from, to)
        _state.update { current ->
            current.copy(
                selectedChapterIds = current.chapters
                    .filter { it.number in lower..upper }
                    .map(Chapter::id)
                    .toSet(),
                showRangeDialog = false,
            )
        }
    }

    private fun addRepository() {
        val url = _state.value.repositoryUrlDraft.trim()
        if (url.isEmpty()) return
        val token = UUID.randomUUID().toString().take(8)
        val hostName = url.removePrefix("https://").removePrefix("http://").substringBefore('/').ifBlank { "New repository" }
        val sourceId = "custom-source-$token"
        val repoId = "repo-custom-$token"
        val repository = RepositoryItem(id = repoId, name = hostName, url = url)
        val extension = ExtensionItem(
            id = "ext-custom-$token",
            name = "$hostName source",
            language = "EN",
            repositoryId = repoId,
            sourceId = sourceId,
            status = ExtensionStatus.AVAILABLE,
        )
        _state.update {
            it.copy(
                repositories = it.repositories + repository,
                extensions = it.extensions + extension,
                repositoryUrlDraft = "",
            )
        }
    }

    private fun removeRepository(repositoryId: String) {
        val before = _state.value
        val removedExtensions = before.extensions.filter { it.repositoryId == repositoryId }
        val removedSourceIds = removedExtensions.map { it.sourceId }.toSet() +
            listOfNotNull(before.repositories.firstOrNull { it.id == repositoryId }?.sourceId)
        val remainingSources = before.sources.filterNot { it.id in removedSourceIds }
        val nextSourceId = if (before.selectedSourceId?.let(removedSourceIds::contains) == true) remainingSources.firstOrNull()?.id else before.selectedSourceId
        val sourceChanged = before.selectedSourceId != nextSourceId
        _state.update {
            it.copy(
                repositories = it.repositories.filterNot { repo -> repo.id == repositoryId },
                extensions = it.extensions.filterNot { extension -> extension.repositoryId == repositoryId },
                sources = remainingSources,
                selectedSourceId = nextSourceId,
                selectedManga = null,
                chapters = emptyList(),
                selectedChapterIds = emptySet(),
                mangaResults = emptyList(),
                isLoading = sourceChanged && nextSourceId != null,
                isLoadingSource = sourceChanged && nextSourceId != null,
                error = null,
            )
        }
        if (nextSourceId != null) loadBrowse(page = 0, sourceSwitch = sourceChanged)
    }

    private fun setExtensionStatus(extensionId: String, status: ExtensionStatus) {
        val selectedSourceBefore = _state.value.selectedSourceId
        val extension = _state.value.extensions.firstOrNull { it.id == extensionId } ?: return
        _state.update { current ->
            val updatedExtensions = current.extensions.map {
                if (it.id == extensionId) it.copy(status = status) else it
            }
            val updatedSources = when (status) {
                ExtensionStatus.INSTALLED, ExtensionStatus.UPDATE_AVAILABLE -> {
                    if (current.sources.any { it.id == extension.sourceId }) current.sources
                    else current.sources + Source(extension.sourceId, extension.name, extension.language)
                }
                ExtensionStatus.AVAILABLE -> current.sources.filterNot { it.id == extension.sourceId }
            }
            val nextSource = current.selectedSourceId?.takeIf { id -> updatedSources.any { it.id == id } }
                ?: updatedSources.firstOrNull()?.id
            current.copy(
                extensions = updatedExtensions,
                sources = updatedSources,
                selectedSourceId = nextSource,
                selectedManga = if (current.selectedSourceId == extension.sourceId && status == ExtensionStatus.AVAILABLE) null else current.selectedManga,
                chapters = if (current.selectedSourceId == extension.sourceId && status == ExtensionStatus.AVAILABLE) emptyList() else current.chapters,
                selectedChapterIds = if (current.selectedSourceId == extension.sourceId && status == ExtensionStatus.AVAILABLE) emptySet() else current.selectedChapterIds,
            )
        }
        val sourceChanged = selectedSourceBefore != _state.value.selectedSourceId
        if (_state.value.selectedSourceId != null && _state.value.selectedManga == null) {
            loadBrowse(page = 0, sourceSwitch = sourceChanged)
        }
    }

    private fun retry() {
        _state.update { it.copy(error = null) }
        val manga = _state.value.selectedManga
        if (manga != null) openManga(manga.id) else loadBrowse(page = 0)
    }

    private fun startDemoKindleCopy(jobId: String) {
        val export = _state.value.exportJobs.firstOrNull { it.id == jobId } ?: return
        if (export.status != ExportUiStatus.COMPLETE || demoKindleCopyJobs[jobId]?.isActive == true) return
        val files = export.files.filter { it.name.endsWith(".azw3", ignoreCase = true) }
        if (files.isEmpty()) return

        val runner = scope.launch(start = CoroutineStart.LAZY) {
            try {
                files.forEachIndexed { index, file ->
                    repeat(8) { step ->
                        delay(110)
                        _state.update { current ->
                            current.copy(
                                kindleCopyStates = current.kindleCopyStates + (jobId to KindleCopyUiState(
                                    status = KindleCopyStatus.COPYING,
                                    completedFiles = index,
                                    totalFiles = files.size,
                                    currentFileName = file.name,
                                    fileProgress = (step + 1) / 8.0,
                                )),
                            )
                        }
                    }
                }
                _state.update { current ->
                    current.copy(kindleCopyStates = current.kindleCopyStates + (jobId to KindleCopyUiState(
                        status = KindleCopyStatus.COMPLETE,
                        completedFiles = files.size,
                        totalFiles = files.size,
                    )))
                }
            } catch (cancelled: CancellationException) {
                _state.update { current ->
                    current.copy(kindleCopyStates = current.kindleCopyStates + (jobId to KindleCopyUiState(
                        status = KindleCopyStatus.CANCELLED,
                        totalFiles = files.size,
                    )))
                }
                throw cancelled
            } finally {
                demoKindleCopyJobs.remove(jobId)
            }
        }
        demoKindleCopyJobs[jobId] = runner
        runner.start()
    }

    private fun startExport() {
        val snapshot = _state.value
        if (snapshot.route == ExportRoute.USB && !snapshot.calibreAvailable) return
        val selected = snapshot.chapters.filter { it.id in snapshot.selectedChapterIds }
        val manga = snapshot.selectedManga ?: return
        if (selected.isEmpty()) return
        val output = runCatching { Path.of(snapshot.outputDirectory).toAbsolutePath().normalize() }.getOrNull() ?: return
        val queued = exportJobManager.enqueue(
            ExportRequest(
                manga = manga,
                chapters = selected,
                route = snapshot.route,
                chaptersPerFile = snapshot.chaptersPerFile,
                outputDirectory = output,
                kindleModel = snapshot.kindleModel,
                cropPageMargins = snapshot.cropPageMargins,
                appearance = snapshot.appearance,
            ),
        ) { stored -> downloadsController.rememberKeepChoice(stored, snapshot.keepChaptersAfterExport) }
        _state.update { current ->
            val latest = exportJobManager.jobs.value.firstOrNull { it.id == queued.id } ?: queued
            current.copy(showExportProgress = true, activeExportJobId = queued.id, showExportsPopover = false)
                .withExportJob(latest)
        }
    }

    private fun hideExportProgress() {
        _state.update { it.copy(showExportProgress = false, activeExportJobId = null) }
    }

    private fun openExportJob(jobId: String) {
        val job = exportJobManager.jobs.value.firstOrNull { it.id == jobId } ?: return
        _state.update { current ->
            current.copy(showExportProgress = true, activeExportJobId = jobId, showExportsPopover = false)
                .withExportJob(job)
        }
    }

    private fun WorkbenchUiState.withExportJob(job: ExportJobUiState): WorkbenchUiState = copy(
        exportStatus = job.status,
        exportTitle = job.mangaTitle,
        exportParts = job.parts,
        exportPartIndex = (job.partIndex - 1).coerceAtLeast(0),
        exportPageIndex = job.completedPages,
        exportPageTotal = job.totalPages,
        exportCurrentPage = job.completedPages,
        exportTotalPages = job.totalPages,
        exportMessage = job.message,
        exportError = job.error,
        exportWarnings = job.warnings,
        filesWritten = job.files.map { "${it.name} · ${it.sizeBytes / (1024 * 1024)} MB" },
        exportOutputDirectory = job.outputDirectory,
    )

    private suspend fun fakeLatency() {
        delay(Random.nextLong(300, 801))
    }

    companion object {
        const val PREVIEW_PAGE_COUNT = 24
    }
}
