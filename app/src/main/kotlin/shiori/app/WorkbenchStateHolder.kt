package shiori.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shiori.app.device.KindleDeviceTransferCoordinator
import shiori.app.library.DownloadLibrary
import shiori.app.library.desktopDownloadLibrary
import shiori.app.ui.AppSection
import shiori.app.ui.reader.ReaderSource
import shiori.app.ui.BrowseMode
import shiori.app.ui.ExportJobUiState
import shiori.app.ui.ExportUiStatus
import shiori.app.ui.ExtensionItem
import shiori.app.ui.ExtensionStatus
import shiori.app.ui.RepositoryItem
import shiori.app.ui.ThemePreference
import shiori.app.ui.WorkbenchError
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchUiState
import shiori.core.Chapter
import shiori.core.ExportPlan
import shiori.core.ExportRoute
import shiori.core.ExportRequest
import shiori.core.Exporter
import shiori.core.KindlePresets
import shiori.core.Page
import shiori.core.Source
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.EngineState
import shiori.engine.ExtensionRepository
import shiori.engine.SourceExtension
import shiori.engine.SuwayomiEngine
import shiori.engine.SuwayomiEngineConfig
import shiori.engine.defaultShioriAppDataDirectory
import shiori.export.CalibreConverter
import shiori.export.CalibreStatus
import shiori.export.ImageProcessingOptions
import shiori.export.ImageProcessor
import shiori.export.KindleExporter
import shiori.export.PageFetchException
import shiori.export.PageFetcher
import shiori.export.PageProvider
import java.awt.Desktop
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import javax.swing.JFileChooser
import javax.swing.JFileChooser.DIRECTORIES_ONLY

class WorkbenchStateHolder internal constructor(
    private val engine: SuwayomiEngine = SuwayomiEngine(
        SuwayomiEngineConfig(appDataDirectory = defaultShioriAppDataDirectory()),
    ),
    private val settingsStore: WorkbenchSettingsStore = WorkbenchSettingsStore(),
    private val calibre: CalibreConverter = CalibreConverter(),
    private val imageProcessor: ImageProcessor = ImageProcessor(),
    library: DownloadLibrary = desktopDownloadLibrary(),
) : WorkbenchController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val savedSettings = settingsStore.load()
    private val _state = MutableStateFlow(
        WorkbenchUiState(
            engineState = engine.state.value,
            kindleModel = KindlePresets.all.firstOrNull { it.id == savedSettings.lastKindleModelId } ?: KindlePresets.default,
            route = savedSettings.lastRoute,
            chaptersPerFile = savedSettings.chaptersPerFile,
            outputDirectory = savedSettings.outputDirectory,
            cropPageMargins = savedSettings.cropPageMargins,
            readerTwoPages = savedSettings.readerTwoPages,
            readerRightToLeft = savedSettings.readerRightToLeft,
            readerOwnWindow = savedSettings.readerOwnWindow,
            keepChaptersAfterExport = savedSettings.keepChaptersAfterExport,
            downloadsDirectory = shiori.app.ui.displayOutputPath(library.root.toString()),
        ),
    )
    override val state: StateFlow<WorkbenchUiState> = _state.asStateFlow()
    private val downloadsController: DownloadsController = DownloadsController(
        scope = scope,
        state = _state,
        engine = engine,
        library = library,
        onOpenManga = {
            appearanceController.close()
            _state.update { it.copy(appearance = shiori.core.ExportAppearance()) }
            // Only a manga that is still opening would replace the saved one. The source and
            // browse loads keep running, so Browse is filled when the user comes back to it.
            openMangaJob?.cancel()
        },
    )
    // Saved chapters are read from disk, so they are never downloaded twice.
    private val libraryEngine: shiori.core.MangaSourceEngine = downloadsController.libraryEngine
    override val readerSource: ReaderSource? get() = downloadsController.readerSource
    private val exporter: Exporter = downloadsController.libraryAware(
        KindleExporter(
            pageProvider = PageProvider { chapter -> libraryEngine.pages(chapter.id) },
            pageFetcher = PageFetcher { page ->
                try {
                    libraryEngine.fetchPageImage(page)
                } catch (error: EngineException) {
                    throw PageFetchException(
                        message = error.displayMessage(),
                        cause = error,
                        retryAfterMillis = error.retryAfter?.toMillis(),
                        rateLimited = error.error == EngineError.RateLimited,
                    )
                }
            },
            imageProcessor = imageProcessor,
            calibre = calibre,
        ),
    )
    private val exportJobManager = ExportJobManager(scope, exporter, onRequestDropped = downloadsController::forgetKeepChoice)
    private val appearanceController: ExportAppearanceController = ExportAppearanceController(scope, _state, libraryEngine)
    private val kindleTransferCoordinator = KindleDeviceTransferCoordinator(
        scope = scope,
        onDeviceStatus = { status -> _state.update { it.copy(kindleDeviceStatus = status) } },
        onCopyState = { jobId, copyState ->
            _state.update { current ->
                current.copy(
                    kindleCopyStates = if (copyState == null) current.kindleCopyStates - jobId
                    else current.kindleCopyStates + (jobId to copyState),
                )
            }
        },
    )

    private val mangaMetadata = VisibleMetadataLoader(
        scope = scope,
        fetch = engine::details,
        onLoading = { id, loading ->
            _state.update { it.copy(loadingMangaMetadata = if (loading) it.loadingMangaMetadata + id else it.loadingMangaMetadata - id) }
        },
        onResult = { id, result ->
            result.getOrNull()?.let { details ->
                _state.update { current ->
                    current.copy(mangaResults = current.mangaResults.map { if (it.id == id) it.copy(author = details.author) else it })
                }
            }
        },
    )
    private val chapterCounts = VisibleMetadataLoader(
        scope = scope,
        fetch = { id -> engine.chapters(id).size },
        concurrency = 2,
        onLoading = { id, loading ->
            _state.update { it.copy(loadingMangaChapterCounts = if (loading) it.loadingMangaChapterCounts + id else it.loadingMangaChapterCounts - id) }
        },
        onResult = { id, result ->
            _state.update { current ->
                val count = result.getOrNull()
                current.copy(
                    mangaChapterCounts = if (count == null) current.mangaChapterCounts else (current.mangaChapterCounts + (id to count)).entries.toList().takeLast(256).associate { it.toPair() },
                    failedMangaChapterCounts = if (count == null) (current.failedMangaChapterCounts + id).toList().takeLast(256).toSet() else current.failedMangaChapterCounts - id,
                )
            }
        },
    )
    private val calibreAvailability = CalibreAvailability(calibre::isAvailable) { status ->
        _state.update {
            it.copy(
                calibreAvailable = status is CalibreStatus.Available,
                calibreHelpText = (status as? CalibreStatus.NotInstalled)?.helpText,
            )
        }
    }
    private var exportPreflightJob: Job? = null
    private var startupJob: Job? = null
    private var requestJob: Job? = null
    /** The [requestJob] that is opening a manga from Browse, if that is what it is doing. */
    private var openMangaJob: Job? = null
    private var searchJob: Job? = null
    private var managerJob: Job? = null
    private var previewJob: Job? = null
    private var closeAfterExportsJob: Job? = null
    // Lazy composables report images in reading order; serialize admission so first-page covers start top-left first.
    private val imageRequestDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val imageJobs = ConcurrentHashMap<String, Job>()
    private val imageReferences = ConcurrentHashMap<String, Int>()
    private val loadedImageSizes = ConcurrentHashMap<String, Pair<Int, Int>>()
    private val imageJobSizes = ConcurrentHashMap<String, Pair<Int, Int>>()
    private val coverImageLoader = CoverImageLoader(
        cacheDirectory = defaultShioriAppDataDirectory().resolve("cache").resolve("covers"),
        fetchImage = { imageUrl -> engine.fetchPageImage(Page(index = -1, imageUrl = imageUrl)) },
    )

    init {
        scope.launch {
            exportJobManager.jobs.collect { jobs ->
                _state.update { current ->
                    val visibleCounts = jobs.asSequence()
                        .filter { it.mangaId == current.selectedManga?.id }
                        .flatMap { it.chapterPageCounts.entries.asSequence() }
                        .associate { it.key to it.value }
                    val withCounts = current.copy(
                        exportJobs = jobs,
                        chapters = current.chapters.map { chapter ->
                            visibleCounts[chapter.id]?.let { count -> if (chapter.pageCount != count) chapter.copy(pageCount = count) else chapter }
                                ?: chapter
                        },
                    )
                    current.activeExportJobId?.let { id -> jobs.firstOrNull { it.id == id } }
                        ?.takeIf { current.showExportProgress }
                        ?.let { withCounts.withExportJob(it) }
                        ?: withCounts
                }
            }
        }
        scope.launch {
            engine.state.collect { engineState ->
                _state.update { current ->
                    current.copy(
                        engineState = engineState,
                        engineStateMessage = (engineState as? EngineState.Failed)?.reason?.displayMessage(),
                    )
                }
            }
        }
        scope.launch { calibreAvailability.refresh() }
        startEngine()
    }

    override fun onEvent(event: WorkbenchEvent) {
        when (event) {
            WorkbenchEvent.Refresh -> refreshOrRetry()
            is WorkbenchEvent.SelectSource -> selectSource(event.sourceId)
            is WorkbenchEvent.SearchChanged -> updateSearch(event.query)
            WorkbenchEvent.SubmitSearch -> {
                // A search from the Downloads section shows its results in Browse.
                downloadsController.showBrowse()
                searchJob?.cancel()
                loadBrowse(page = 0)
            }
            is WorkbenchEvent.SetBrowseMode -> {
                _state.update {
                    it.copy(browseMode = event.mode, selectedManga = if (it.openedSavedMangaId != null) it.selectedManga else null, loadingMangaId = null, resultPage = 0)
                }
                loadBrowse(page = 0)
            }
            WorkbenchEvent.LoadMore -> if (!_state.value.isLoading) {
                loadBrowse(page = _state.value.resultPage + 1, append = true)
            }
            is WorkbenchEvent.LoadRemoteImage -> loadRemoteImage(event.imageUrl, event.maxWidthPx, event.maxHeightPx, event.sourceIcon)
            is WorkbenchEvent.ReleaseRemoteImage -> releaseRemoteImage(event.imageUrl)
            is WorkbenchEvent.LoadMangaMetadata -> mangaMetadata.retain(event.mangaId)
            is WorkbenchEvent.ReleaseMangaMetadata -> mangaMetadata.release(event.mangaId)
            is WorkbenchEvent.LoadMangaChapterCount -> chapterCounts.retain(event.mangaId)
            is WorkbenchEvent.ReleaseMangaChapterCount -> chapterCounts.release(event.mangaId)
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
            is WorkbenchEvent.SetChaptersPerFile -> updateSettings { copy(chaptersPerFile = event.value.coerceAtLeast(1)) }
            is WorkbenchEvent.SetCropPageMargins -> {
                updateSettings { copy(cropPageMargins = event.enabled) }
                if (_state.value.showPreview) openPreview()
            }
            is WorkbenchEvent.SetRoute -> {
                updateSettings { copy(route = event.route) }
                if (event.route == ExportRoute.USB) scope.launch { calibreAvailability.refresh() }
            }
            is WorkbenchEvent.SetKindleModel -> KindlePresets.all.firstOrNull { it.id == event.modelId }?.let { model ->
                updateSettings { copy(kindleModel = model) }
                if (_state.value.showPreview) openPreview()
            }
            WorkbenchEvent.OpenRepositoryManager -> {
                _state.update { it.copy(showRepositoryManager = true, showSettings = false, repositoryOperationError = null) }
                refreshManagerData()
            }
            WorkbenchEvent.CloseRepositoryManager -> _state.update { it.copy(showRepositoryManager = false, showRepositoryTrustWarning = false) }
            is WorkbenchEvent.RepositoryUrlChanged -> _state.update { it.copy(repositoryUrlDraft = event.value, repositoryOperationError = null) }
            WorkbenchEvent.AddRepository -> requestAddRepository()
            WorkbenchEvent.ConfirmAddRepository -> addRepository()
            WorkbenchEvent.CancelAddRepository -> _state.update { it.copy(showRepositoryTrustWarning = false) }
            is WorkbenchEvent.RemoveRepository -> removeRepository(event.repositoryId)
            is WorkbenchEvent.SetLanguageFilter -> {
                _state.update { it.copy(languageFilter = event.language, extensionSearchQuery = "") }
                refreshManagerData()
            }
            is WorkbenchEvent.ExtensionSearchChanged -> _state.update { it.copy(extensionSearchQuery = event.query) }
            is WorkbenchEvent.SetExtensionStatus -> setExtensionStatus(event.extensionId, event.status)
            WorkbenchEvent.OpenExportAppearance -> appearanceController.open()
            WorkbenchEvent.CloseExportAppearance -> appearanceController.close()
            is WorkbenchEvent.SetExportAppearance -> _state.update { it.copy(appearance = event.appearance) }
            is WorkbenchEvent.LoadExportCover -> appearanceController.load(event.chapterId, event.force)
            WorkbenchEvent.OpenPreview -> openPreview()
            WorkbenchEvent.ClosePreview -> {
                previewJob?.cancel()
                _state.update { it.copy(showPreview = false, previewLoading = false) }
            }
            is WorkbenchEvent.MovePreviewPage -> _state.update { current ->
                current.copy(previewPageIndex = (current.previewPageIndex + event.delta).coerceIn(0, (current.previewPages.size - 1).coerceAtLeast(0)))
            }
            WorkbenchEvent.ChooseOutputFolder -> chooseOutputFolder()
            WorkbenchEvent.StartExport -> startExport()
            WorkbenchEvent.CancelExport -> _state.value.activeExportJobId?.let(exportJobManager::cancel)
            WorkbenchEvent.RunExportInBackground, WorkbenchEvent.CloseExportProgress -> hideExportProgress()
            WorkbenchEvent.ToggleExportsPopover -> _state.update { it.copy(showExportsPopover = !it.showExportsPopover) }
            WorkbenchEvent.RefreshKindleDevice -> kindleTransferCoordinator.refresh()
            WorkbenchEvent.EjectKindle -> kindleTransferCoordinator.eject()
            WorkbenchEvent.RetryKindleConnection -> kindleTransferCoordinator.retryConnection()
            is WorkbenchEvent.CopyJobToKindle -> {
                val job = exportJobManager.jobs.value.firstOrNull { it.id == event.jobId }
                if (job != null) kindleTransferCoordinator.copy(job, _state.value.kindleDeviceStatus)
            }
            is WorkbenchEvent.CancelKindleCopy -> kindleTransferCoordinator.cancel(event.jobId)
            is WorkbenchEvent.OpenExportJobDialog -> openExportJob(event.jobId)
            is WorkbenchEvent.CancelExportJob -> exportJobManager.cancel(event.jobId)
            is WorkbenchEvent.RetryExportJob -> retryExport(event.jobId)
            is WorkbenchEvent.DismissExportJob -> {
                exportJobManager.dismiss(event.jobId)
                kindleTransferCoordinator.forget(event.jobId)
                if (_state.value.activeExportJobId == event.jobId) hideExportProgress()
            }
            is WorkbenchEvent.ShowExportJobInFolder -> showOutputFolder(event.jobId)
            WorkbenchEvent.RequestWindowClose -> requestWindowClose()
            WorkbenchEvent.KeepExportsRunning -> _state.update { it.copy(showCloseWithExportsWarning = false) }
            WorkbenchEvent.CancelExportsAndQuit -> cancelExportsAndQuit()
            WorkbenchEvent.ShowInFolder -> showOutputFolder(_state.value.activeExportJobId)
            WorkbenchEvent.OpenSettings -> _state.update { it.copy(showSettings = true) }
            WorkbenchEvent.CloseSettings -> _state.update { it.copy(showSettings = false) }
            is WorkbenchEvent.SetThemePreference -> _state.update { it.copy(themePreference = event.preference) }
            WorkbenchEvent.Retry -> retry()
            WorkbenchEvent.ToggleSynopsis -> _state.update { it.copy(synopsisExpanded = !it.synopsisExpanded) }
            is WorkbenchEvent.SetSection -> {
                downloadsController.handle(event)
                if (event.section == AppSection.BROWSE) reloadBrowseIfEmpty()
            }
            is WorkbenchEvent.SetRightPaneMode, WorkbenchEvent.DownloadSelectedChapters,
            is WorkbenchEvent.CancelDownload, is WorkbenchEvent.DismissDownload, is WorkbenchEvent.OpenReader,
            WorkbenchEvent.CloseReader, is WorkbenchEvent.SelectShelfManga, is WorkbenchEvent.OpenSavedManga,
            WorkbenchEvent.CloseSavedManga, is WorkbenchEvent.RemoveSavedManga, is WorkbenchEvent.DownloadMissingChapters,
            is WorkbenchEvent.DownloadChapters, is WorkbenchEvent.ShowMangaFolder -> downloadsController.handle(event)
            is WorkbenchEvent.SetKeepChaptersAfterExport -> updateSettings { copy(keepChaptersAfterExport = event.enabled) }
            is WorkbenchEvent.SetReaderTwoPages -> updateSettings { copy(readerTwoPages = event.enabled) }
            is WorkbenchEvent.SetReaderRightToLeft -> updateSettings { copy(readerRightToLeft = event.enabled) }
            is WorkbenchEvent.SetReaderOwnWindow -> updateSettings { copy(readerOwnWindow = event.enabled) }
            WorkbenchEvent.ShowDownloadsFolder -> showDownloadsFolder()
        }
    }

    override fun close() {
        startupJob?.cancel()
        requestJob?.cancel()
        searchJob?.cancel()
        managerJob?.cancel()
        previewJob?.cancel()
        exportJobManager.jobs.value.filter { it.status == ExportUiStatus.RUNNING || it.status == ExportUiStatus.QUEUED }
            .forEach { exportJobManager.cancel(it.id) }
        downloadsController.close()
        closeAfterExportsJob?.cancel()
        imageJobs.values.forEach(Job::cancel)
        imageJobs.clear()
        imageReferences.clear()
        loadedImageSizes.clear()
        imageJobSizes.clear()
        kindleTransferCoordinator.close()
        appearanceController.close()
        mangaMetadata.close()
        chapterCounts.close()
        scope.cancel()
        engine.close()
    }

    private fun refreshOrRetry() {
        if (_state.value.engineState !is EngineState.Ready) {
            retry()
            return
        }
        refreshSources(preferEnglish = false)
        refreshManagerData()
    }

    /** Browse can be empty with nothing on its way, for example after a load was cancelled: load it again. */
    private fun reloadBrowseIfEmpty() {
        val current = _state.value
        if (current.engineState !is EngineState.Ready || current.selectedManga != null) return
        if (current.isLoading || requestJob?.isActive == true || searchJob?.isActive == true || startupJob?.isActive == true) return
        if (current.sources.isEmpty()) refreshSources(preferEnglish = false)
        else if (current.mangaResults.isEmpty()) loadBrowse(page = 0)
    }

    private fun startEngine() {
        startupJob?.cancel()
        startupJob = scope.launch {
            try {
                engine.start()
                refreshSources(preferEnglish = true)
                refreshManagerData()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update { it.copy(engineState = engine.state.value, engineStateMessage = error.displayMessage()) }
            }
        }
    }

    private fun retry() {
        _state.update { it.copy(error = null, errorDetails = null, engineStateMessage = null) }
        if (_state.value.engineState !is EngineState.Ready) startEngine()
        else if (_state.value.selectedManga != null) openManga(_state.value.selectedManga!!.id)
        else loadBrowse(page = 0)
    }

    private fun refreshSources(preferEnglish: Boolean) {
        requestJob?.cancel()
        requestJob = scope.launch {
            try {
                refreshSourcesNow(preferEnglish)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                setBrowseError(error)
            }
        }
    }

    private suspend fun refreshSourcesNow(preferEnglish: Boolean) {
        _state.update { it.copy(isLoading = true, isLoadingSource = false, error = null, errorDetails = null) }
        val sources = engine.listSources()
        val previousId = _state.value.selectedSourceId
        val nextId = when {
            preferEnglish -> preferredSource(sources)?.id
            previousId != null && sources.any { it.id == previousId && !it.isLocalSource() } -> previousId
            else -> preferredSource(sources)?.id
        }
        val switched = previousId != nextId
        _state.update {
            // A saved manga opened from the Downloads shelf stays open while Browse reloads behind it.
            val keepOpenManga = it.openedSavedMangaId != null
            it.copy(
                sources = sources,
                selectedSourceId = nextId,
                selectedManga = if (keepOpenManga) it.selectedManga else null,
                chapters = if (keepOpenManga) it.chapters else emptyList(),
                selectedChapterIds = if (keepOpenManga) it.selectedChapterIds else emptySet(),
                mangaResults = if (switched) emptyList() else it.mangaResults,
                resultPage = 0,
                canLoadMore = false,
                isLoading = false,
                isLoadingSource = false,
                error = null,
                errorDetails = null,
            )
        }
        if (nextId != null) fetchBrowseNow(page = 0, sourceSwitch = switched)
    }

    private fun preferredSource(sources: List<Source>): Source? =
        sources.firstOrNull { it.lang.equals("en", ignoreCase = true) && !it.isLocalSource() }
            ?: sources.firstOrNull { !it.isLocalSource() }

    private fun Source.isLocalSource(): Boolean {
        val normalizedName = name.trim().lowercase()
        return normalizedName == "local" || normalizedName == "local source" ||
            extensionPackageName?.endsWith(".source.local", ignoreCase = true) == true
    }

    private fun selectSource(sourceId: String) {
        if (_state.value.selectedSourceId == sourceId) return
        searchJob?.cancel()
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
                errorDetails = null,
            )
        }
        loadBrowse(page = 0, sourceSwitch = true)
    }

    private fun updateSearch(query: String) {
        // A search from the Downloads section shows its results in Browse.
        downloadsController.showBrowse()
        searchJob?.cancel()
        _state.update { it.copy(searchQuery = query, selectedManga = null, loadingMangaId = null, isLoading = true, isLoadingSource = false, error = null, errorDetails = null) }
        searchJob = scope.launch {
            delay(300)
            loadBrowse(page = 0)
        }
    }

    private fun loadBrowse(page: Int, append: Boolean = false, sourceSwitch: Boolean = false) {
        requestJob?.cancel()
        requestJob = scope.launch {
            try {
                fetchBrowseNow(page, append, sourceSwitch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                setBrowseError(error)
            }
        }
    }

    private suspend fun fetchBrowseNow(page: Int, append: Boolean = false, sourceSwitch: Boolean = false) {
        val snapshot = _state.value
        val sourceId = snapshot.selectedSourceId
        if (sourceId == null) {
            _state.update { it.copy(mangaResults = emptyList(), isLoading = false, isLoadingSource = false, canLoadMore = false) }
            return
        }
        _state.update {
            it.copy(isLoading = true, isLoadingSource = sourceSwitch, error = null, errorDetails = null, selectedManga = if (append || it.openedSavedMangaId != null) it.selectedManga else null, loadingMangaId = null)
        }
        try {
            engine.initializeLowQualityCoverPreference(sourceId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // A source without configurable cover preferences should still be browsable.
        }
        val apiPage = page + 1
        val result = when {
            snapshot.searchQuery.isNotBlank() -> engine.searchPage(sourceId, snapshot.searchQuery.trim(), apiPage)
            snapshot.browseMode == BrowseMode.LATEST -> engine.latestPage(sourceId, apiPage)
            else -> engine.popularPage(sourceId, apiPage)
        }
        _state.update { current ->
            current.copy(
                mangaResults = if (append) current.mangaResults + result.results else result.results,
                browseRevision = current.browseRevision + if (append) 0 else 1,
                resultPage = page,
                canLoadMore = result.hasNextPage,
                isLoading = false,
                isLoadingSource = false,
                error = null,
                errorDetails = null,
            )
        }
    }

    private fun loadRemoteImage(imageUrl: String, maxWidthPx: Int, maxHeightPx: Int, sourceIcon: Boolean) {
        if (imageUrl.isBlank()) return
        imageReferences.compute(imageUrl) { _, count -> (count ?: 0) + 1 }
        val current = _state.value
        val requestedSize = maxWidthPx to maxHeightPx
        val cachedSize = loadedImageSizes[imageUrl]
        val runningSize = imageJobSizes[imageUrl]
        val hasImage = imageUrl in current.remoteImages
        val isLoading = imageUrl in current.loadingImageUrls
        val loadedSizeIsEnough = hasImage && cachedSize != null && cachedSize.first >= maxWidthPx && cachedSize.second >= maxHeightPx
        val runningSizeIsEnough = isLoading && runningSize != null && runningSize.first >= maxWidthPx && runningSize.second >= maxHeightPx
        if (loadedSizeIsEnough || runningSizeIsEnough) return
        imageJobs[imageUrl]?.takeIf(Job::isActive)?.let { previousJob ->
            imageJobs.remove(imageUrl, previousJob)
            previousJob.cancel()
        }
        if (imageUrl in current.failedImageUrls && !hasImage) return
        imageJobSizes[imageUrl] = requestedSize
        _state.update { it.copy(loadingImageUrls = it.loadingImageUrls + imageUrl) }
        val job = scope.launch(imageRequestDispatcher, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val ownJob = currentCoroutineContext()[Job]
            try {
                val image = coverImageLoader.load(imageUrl, maxWidthPx, maxHeightPx, sourceIcon)
                if (ownJob != null && imageJobs[imageUrl] === ownJob && imageReferences.containsKey(imageUrl)) {
                    loadedImageSizes[imageUrl] = requestedSize
                    _state.update {
                        it.copy(
                            remoteImages = it.remoteImages + (imageUrl to image),
                            loadingImageUrls = it.loadingImageUrls - imageUrl,
                            failedImageUrls = it.failedImageUrls - imageUrl,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                if (ownJob != null && imageJobs[imageUrl] === ownJob) {
                    _state.update { it.copy(loadingImageUrls = it.loadingImageUrls - imageUrl) }
                }
                throw cancelled
            } catch (_: Throwable) {
                if (ownJob != null && imageJobs[imageUrl] === ownJob) {
                    _state.update {
                        it.copy(
                            loadingImageUrls = it.loadingImageUrls - imageUrl,
                            failedImageUrls = it.failedImageUrls + imageUrl,
                        )
                    }
                }
            } finally {
                ownJob?.let { if (imageJobs.remove(imageUrl, it)) imageJobSizes.remove(imageUrl, requestedSize) }
            }
        }
        imageJobs[imageUrl] = job
        job.start()
    }

    private fun releaseRemoteImage(imageUrl: String) {
        val remaining = imageReferences.computeIfPresent(imageUrl) { _, count -> if (count <= 1) null else count - 1 }
        if (remaining != null) return
        imageJobs.remove(imageUrl)?.cancel()
        loadedImageSizes.remove(imageUrl)
        imageJobSizes.remove(imageUrl)
        _state.update {
            it.copy(
                remoteImages = it.remoteImages - imageUrl,
                loadingImageUrls = it.loadingImageUrls - imageUrl,
                failedImageUrls = it.failedImageUrls - imageUrl,
            )
        }
    }

    private fun openManga(mangaId: String) {
        appearanceController.close()
        _state.update { it.copy(appearance = shiori.core.ExportAppearance()) }
        requestJob?.cancel()
        requestJob = scope.launch {
            _state.update { it.copy(isLoading = true, isLoadingSource = false, loadingMangaId = mangaId, error = null, errorDetails = null, openedSavedMangaId = null, selectedManga = null, chapters = emptyList()) }
            try {
                val manga = libraryEngine.details(mangaId)
                val chapters = libraryEngine.chapters(mangaId)
                _state.update {
                    it.copy(
                        openedSavedMangaId = null,
                        selectedManga = manga,
                        mangaResults = it.mangaResults.map { item -> if (item.id == manga.id) item.copy(author = manga.author) else item },
                        chapters = chapters,
                        chapterRevision = it.chapterRevision + 1,
                        selectedChapterIds = emptySet(),
                        loadingMangaId = null,
                        isLoading = false,
                        isLoadingSource = false,
                        error = null,
                        errorDetails = null,
                        synopsisExpanded = false,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                setBrowseError(error)
            }
        }.also { openMangaJob = it }
    }

    private fun applyRange() {
        val from = _state.value.rangeFrom.toDoubleOrNull() ?: return
        val to = _state.value.rangeTo.toDoubleOrNull() ?: return
        val lower = minOf(from, to)
        val upper = maxOf(from, to)
        _state.update { current ->
            current.copy(
                selectedChapterIds = current.chapters.filter { it.number in lower..upper }.map(Chapter::id).toSet(),
                showRangeDialog = false,
            )
        }
    }

    private fun requestAddRepository() {
        val draft = _state.value.repositoryUrlDraft.trim()
        val uri = runCatching { URI(draft) }.getOrNull()
        if (uri == null || uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) {
            _state.update { it.copy(repositoryOperationError = "Enter a valid HTTPS repository URL.") }
            return
        }
        _state.update { it.copy(showRepositoryTrustWarning = true, repositoryOperationError = null) }
    }

    private fun addRepository() {
        val url = _state.value.repositoryUrlDraft.trim()
        _state.update { it.copy(showRepositoryTrustWarning = false, repositoriesLoading = true, repositoryOperationError = null) }
        managerJob?.cancel()
        managerJob = scope.launch {
            try {
                engine.addRepository(url)
                loadManagerData()
                _state.update { it.copy(repositoryUrlDraft = "", repositoriesLoading = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update { it.copy(repositoriesLoading = false, repositoryOperationError = error.displayMessage()) }
            }
        }
    }

    private fun removeRepository(repositoryId: String) {
        managerJob?.cancel()
        managerJob = scope.launch {
            _state.update { it.copy(repositoriesLoading = true, repositoryOperationError = null) }
            try {
                engine.removeRepository(repositoryId)
                loadManagerData()
                requestJob?.cancel()
                refreshSourcesNow(preferEnglish = false)
                _state.update { it.copy(repositoriesLoading = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update { it.copy(repositoriesLoading = false, repositoryOperationError = error.displayMessage()) }
            }
        }
    }

    private fun refreshManagerData() {
        if (_state.value.engineState !is EngineState.Ready) return
        managerJob?.cancel()
        managerJob = scope.launch { loadManagerData() }
    }

    private suspend fun loadManagerData() {
        if (_state.value.engineState !is EngineState.Ready) return
        _state.update { it.copy(repositoriesLoading = true, repositoryOperationError = null) }
        try {
            val repositories = engine.listRepositories()
            val extensions = engine.refreshExtensions(languageCode(_state.value.languageFilter))
            val sources = _state.value.sources
            _state.update {
                it.copy(
                    repositories = repositories.map { it.toRepositoryItem() },
                    extensions = extensions.map { extension -> extension.toExtensionItem(repositories, sources) },
                    repositoriesLoading = false,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            _state.update { it.copy(repositoriesLoading = false, repositoryOperationError = error.displayMessage()) }
        }
    }

    private fun setExtensionStatus(extensionId: String, status: ExtensionStatus) {
        val extension = _state.value.extensions.firstOrNull { it.id == extensionId } ?: return
        managerJob?.cancel()
        managerJob = scope.launch {
            _state.update { it.copy(busyExtensionId = extensionId, repositoryOperationError = null) }
            try {
                when (status) {
                    ExtensionStatus.AVAILABLE -> engine.installExtension(extensionId)
                    ExtensionStatus.INSTALLED -> engine.uninstallExtension(extensionId)
                    ExtensionStatus.UPDATE_AVAILABLE -> engine.updateExtension(extensionId)
                }
                requestJob?.cancel()
                refreshSourcesNow(preferEnglish = status == ExtensionStatus.AVAILABLE)
                loadManagerData()
                _state.update { it.copy(busyExtensionId = null, repositoriesLoading = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update { it.copy(busyExtensionId = null, repositoriesLoading = false, repositoryOperationError = error.displayMessage()) }
            }
        }
    }

    private fun openPreview() {
        val snapshot = _state.value
        val manga = snapshot.selectedManga
        val chapter = snapshot.chapters.firstOrNull { it.id in snapshot.selectedChapterIds }
        if (manga == null || chapter == null) {
            _state.update { it.copy(showPreview = true, previewPages = emptyList(), previewError = "Select a chapter before previewing pages.", previewLoading = false) }
            return
        }
        previewJob?.cancel()
        _state.update { it.copy(showPreview = true, previewLoading = true, previewError = null, previewPages = emptyList(), previewPageIndex = 0) }
        previewJob = scope.launch {
            try {
                val model = _state.value.kindleModel
                val allPages = libraryEngine.pages(chapter.id).sortedBy(Page::index)
                if (allPages.isEmpty()) throw IllegalStateException("Chapter ${chapter.name} has no pages")
                _state.update { current ->
                    current.copy(chapters = current.chapters.map { item ->
                        if (item.id == chapter.id && item.pageCount != allPages.size) item.copy(pageCount = allPages.size) else item
                    })
                }
                val processed = allPages.take(PREVIEW_PAGE_LIMIT).map { page ->
                    val raw = libraryEngine.fetchPageImage(page)
                    withContext(Dispatchers.Default) {
                        imageProcessor.previewPage(raw, model, ImageProcessingOptions(
                            rightToLeft = true,
                            cropPageMargins = _state.value.cropPageMargins,
                        ))
                    }
                }
                _state.update { it.copy(previewPages = processed, previewLoading = false, previewError = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update { it.copy(previewLoading = false, previewError = error.displayMessage()) }
            }
        }
    }

    private fun chooseOutputFolder() {
        val currentDirectory = _state.value.outputDirectory.takeIf(String::isNotBlank)?.let { java.io.File(it) }
        val chooser = currentDirectory?.let(::JFileChooser) ?: JFileChooser()
        chooser.dialogTitle = "Choose export folder"
        chooser.fileSelectionMode = DIRECTORIES_ONLY
        chooser.isAcceptAllFileFilterUsed = false
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            val selected = chooser.selectedFile?.toPath() ?: return
            updateSettings { copy(outputDirectory = selected.toAbsolutePath().normalize().toString()) }
        }
    }

    private fun startExport() {
        if (exportPreflightJob?.isActive == true) return
        val snapshot = _state.value
        val manga = snapshot.selectedManga ?: return
        val chapters = snapshot.chapters
            .filter { it.id in snapshot.selectedChapterIds }
            .sortedWith(compareBy<Chapter> { it.number }.thenBy { it.uploadDate })
        if (chapters.isEmpty()) return
        val output = runCatching { Path.of(snapshot.outputDirectory).toAbsolutePath().normalize() }.getOrNull()
        if (output == null) {
            _state.update { it.copy(showExportProgress = true, exportStatus = ExportUiStatus.FAILED, exportError = "Choose a valid output folder.") }
            return
        }
        val request = ExportRequest(
            manga = manga,
            chapters = chapters,
            route = snapshot.route,
            chaptersPerFile = snapshot.chaptersPerFile,
            outputDirectory = output,
            kindleModel = snapshot.kindleModel,
            cropPageMargins = snapshot.cropPageMargins,
            appearance = snapshot.appearance,
        )
        // The setting as it is when Export is pressed, also for a later retry.
        val keepChapters = snapshot.keepChaptersAfterExport
        exportPreflightJob = scope.launch {
            if (!calibreAvailability.canExport(request.route)) {
                _state.update {
                    it.copy(
                        showExportProgress = true,
                        activeExportJobId = null,
                        exportStatus = ExportUiStatus.FAILED,
                        exportError = it.calibreHelpText ?: "USB export requires Calibre. Install it, or use Send to Kindle.",
                    )
                }
                return@launch
            }
            val queuedJob = exportJobManager.enqueue(request) { stored -> downloadsController.rememberKeepChoice(stored, keepChapters) }
            _state.update { current ->
                val latest = exportJobManager.jobs.value.firstOrNull { it.id == queuedJob.id } ?: queuedJob
                current.copy(showExportProgress = true, activeExportJobId = queuedJob.id, showExportsPopover = false)
                    .withExportJob(latest)
            }
        }
    }

    private fun retryExport(jobId: String) {
        exportJobManager.retryAfterPreflight(jobId) { request ->
            if (calibreAvailability.canExport(request.route)) null
            else _state.value.calibreHelpText ?: "USB export requires Calibre. Install it, then retry."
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

    private fun requestWindowClose() {
        val hasActiveJobs = downloadsController.hasActiveDownloads ||
            exportJobManager.jobs.value.any { it.status == ExportUiStatus.QUEUED || it.status == ExportUiStatus.RUNNING }
        if (hasActiveJobs) _state.update { it.copy(showCloseWithExportsWarning = true) }
        else _state.update { it.copy(closeWindowRequested = true) }
    }

    private fun cancelExportsAndQuit() {
        if (closeAfterExportsJob?.isActive == true) return
        _state.update { it.copy(showCloseWithExportsWarning = false) }
        closeAfterExportsJob = scope.launch {
            exportJobManager.cancelAllAndJoin()
            downloadsController.cancelAllAndJoin()
            _state.update { it.copy(closeWindowRequested = true) }
        }
    }

    private fun showOutputFolder(jobId: String? = null) {
        val selectedPath = jobId?.let { id -> exportJobManager.jobs.value.firstOrNull { it.id == id }?.outputDirectory }
            ?: _state.value.outputDirectory
        val directory = runCatching { Path.of(selectedPath).toAbsolutePath().normalize() }.getOrNull() ?: return
        runCatching { Files.createDirectories(directory) }
        runCatching {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile())
            else {
                val command = if (System.getProperty("os.name", "").lowercase().contains("mac")) "open" else "xdg-open"
                ProcessBuilder(command, directory.toString()).start()
            }
        }.onFailure { error -> _state.update { it.copy(exportError = "Could not open folder: ${error.message}") } }
    }

    private fun showDownloadsFolder() {
        val directory = downloadsController.library.root
        scope.launch(Dispatchers.IO) {
            runCatching {
                Files.createDirectories(directory)
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile())
                else ProcessBuilder("xdg-open", directory.toString()).start()
            }.onFailure { error -> System.err.println("Could not open the downloads folder: ${error.message}") }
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
        filesWritten = job.files.map { "${it.name} · ${formatSize(it.sizeBytes)}" },
        exportOutputDirectory = job.outputDirectory,
    )

    private fun setBrowseError(error: Throwable) {
        val engineError = (error as? EngineException)?.error
        val mapped = when (engineError) {
            EngineError.RateLimited -> WorkbenchError.RATE_LIMITED
            is EngineError.ExtensionFailed -> WorkbenchError.EXTENSION_FAILED
            else -> WorkbenchError.FETCH_FAILED
        }
        _state.update {
            it.copy(
                isLoading = false,
                isLoadingSource = false,
                loadingMangaId = null,
                error = mapped,
                errorDetails = error.displayMessage(),
            )
        }
    }

    private inline fun updateSettings(transform: WorkbenchUiState.() -> WorkbenchUiState) {
        val updated = _state.updateAndGet { it.transform() }
        settingsStore.save(
            WorkbenchSettings(
                lastKindleModelId = updated.kindleModel.id,
                lastRoute = updated.route,
                chaptersPerFile = updated.chaptersPerFile,
                outputDirectory = updated.outputDirectory,
                cropPageMargins = updated.cropPageMargins,
                readerTwoPages = updated.readerTwoPages,
                readerRightToLeft = updated.readerRightToLeft,
                readerOwnWindow = updated.readerOwnWindow,
                keepChaptersAfterExport = updated.keepChaptersAfterExport,
            ),
        )
    }

    private fun languageCode(language: String): String? = language.takeUnless { it.equals("All", true) }

    private fun ExtensionRepository.toRepositoryItem() = RepositoryItem(
        id = indexUrl,
        name = name,
        url = indexUrl,
    )

    private fun SourceExtension.toExtensionItem(repositories: List<ExtensionRepository>, sources: List<Source>) = ExtensionItem(
        id = packageName,
        name = name,
        language = language,
        repositoryId = repositoryIndexUrl ?: repositories.firstOrNull()?.indexUrl.orEmpty(),
        sourceId = sources.firstOrNull { it.extensionPackageName == packageName }?.id.orEmpty(),
        status = when {
            !isInstalled -> ExtensionStatus.AVAILABLE
            hasUpdate -> ExtensionStatus.UPDATE_AVAILABLE
            else -> ExtensionStatus.INSTALLED
        },
    )

    private fun Throwable.displayMessage(): String = when (this) {
        is EngineException -> when (val reason = error) {
            EngineError.NetworkUnavailable -> "Network unavailable. Check your connection and retry."
            EngineError.RateLimited -> "The server or source rate-limited this request. Try again shortly."
            EngineError.ServerNotReady -> "The local source engine is not ready yet."
            is EngineError.ExtensionFailed -> reason.message
            is EngineError.Other -> reason.message
            // Only the Android engine reports these.
            is EngineError.CloudflareChallenge, is EngineError.IncompatibleExtension -> reason.toString()
        }
        else -> message ?: "The operation failed. Try again."
    }

    private fun EngineError.displayMessage(): String = when (this) {
        EngineError.NetworkUnavailable -> "Could not reach the Suwayomi release or server. Check your connection and retry."
        EngineError.RateLimited -> "The server or source rate-limited this request. Try again shortly."
        EngineError.ServerNotReady -> "The local Suwayomi server did not become ready."
        is EngineError.ExtensionFailed -> message
        is EngineError.Other -> message
        // Only the Android engine reports these.
        is EngineError.CloudflareChallenge, is EngineError.IncompatibleExtension -> toString()
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }


    private companion object {
        const val PREVIEW_PAGE_LIMIT = 4
    }
}
