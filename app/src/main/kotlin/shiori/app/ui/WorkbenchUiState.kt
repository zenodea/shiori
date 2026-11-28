package shiori.app.ui

import androidx.compose.ui.graphics.ImageBitmap
import shiori.app.device.KindleDeviceStatus
import shiori.app.library.DownloadJob
import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.ExportAppearance
import shiori.app.CoverPreviewSource
import shiori.core.ExportRoute
import shiori.core.FilePart
import shiori.core.KindleModel
import shiori.core.KindlePresets
import shiori.core.Manga
import shiori.core.Source
import shiori.engine.EngineState

enum class BrowseMode {
    POPULAR,
    LATEST,
}

enum class WorkbenchError {
    FETCH_FAILED,
    RATE_LIMITED,
    EXTENSION_FAILED,
}

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppSection {
    BROWSE,
    DOWNLOADS,
}

/** What the right pane does with the selected chapters. */
enum class RightPaneMode {
    EXPORT,
    SAVE,
}

/** The reader window is open on this chapter of this manga. */
data class ReaderRequest(val mangaId: String, val chapterId: String)

enum class ExtensionStatus {
    AVAILABLE,
    INSTALLED,
    UPDATE_AVAILABLE,
}

enum class ExportUiStatus {
    QUEUED,
    RUNNING,
    COMPLETE,
    CANCELLED,
    FAILED,
}

data class ExportJobFile(val name: String, val sizeBytes: Long)

data class ExportJobUiState(
    val id: String,
    val mangaId: String,
    val mangaTitle: String,
    val status: ExportUiStatus,
    val outputDirectory: String,
    val chapterPageCounts: Map<String, Int> = emptyMap(),
    val partIndex: Int = 1,
    val partCount: Int = 1,
    val completedPages: Int = 0,
    val totalPages: Int = 0,
    val parts: List<FilePart> = emptyList(),
    val files: List<ExportJobFile> = emptyList(),
    val warnings: List<String> = emptyList(),
    val message: String? = null,
    val error: String? = null,
    val coverUrl: String? = null,
    val route: ExportRoute = ExportRoute.SEND_TO_KINDLE,
)

data class RepositoryItem(
    val id: String,
    val name: String,
    val url: String,
    val sourceId: String? = null,
)

data class ExtensionItem(
    val id: String,
    val name: String,
    val language: String,
    val repositoryId: String,
    val sourceId: String,
    val status: ExtensionStatus,
)

data class WorkbenchUiState(
    val sources: List<Source> = emptyList(),
    val selectedSourceId: String? = null,
    val mangaResults: List<Manga> = emptyList(),
    // Advance only when a replacement result/chapter set commits, never on append or metadata.
    val browseRevision: Long = 0,
    val chapterRevision: Long = 0,
    val loadingMangaMetadata: Set<String> = emptySet(),
    val remoteImages: Map<String, ImageBitmap> = emptyMap(),
    val loadingImageUrls: Set<String> = emptySet(),
    val failedImageUrls: Set<String> = emptySet(),
    val searchQuery: String = "",
    val browseMode: BrowseMode = BrowseMode.POPULAR,
    val resultPage: Int = 0,
    val canLoadMore: Boolean = false,
    val selectedManga: Manga? = null,
    val chapters: List<Chapter> = emptyList(),
    val mangaChapterCounts: Map<String, Int> = emptyMap(),
    val loadingMangaChapterCounts: Set<String> = emptySet(),
    val failedMangaChapterCounts: Set<String> = emptySet(),
    val selectedChapterIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isLoadingSource: Boolean = false,
    val loadingMangaId: String? = null,
    val error: WorkbenchError? = null,
    val errorDetails: String? = null,
    val engineState: EngineState = EngineState.Stopped,
    val engineStateMessage: String? = null,
    val isFakeMode: Boolean = false,
    val repositoriesLoading: Boolean = false,
    val repositoryOperationError: String? = null,
    val showRepositoryTrustWarning: Boolean = false,
    val busyExtensionId: String? = null,
    val extensionSearchQuery: String = "",
    val repositories: List<RepositoryItem> = emptyList(),
    val extensions: List<ExtensionItem> = emptyList(),
    val languageFilter: String = "All",
    val repositoryUrlDraft: String = "",
    val showRepositoryManager: Boolean = false,
    val showRangeDialog: Boolean = false,
    val rangeFrom: String = "1",
    val rangeTo: String = "10",
    val appearance: ExportAppearance = ExportAppearance(),
    val showExportAppearance: Boolean = false,
    val coverPreviewSource: CoverPreviewSource? = null,
    val coverPreviewLoading: Boolean = false,
    val coverPreviewError: String? = null,
    val showPreview: Boolean = false,
    val previewPageIndex: Int = 0,
    val previewPages: List<ByteArray> = emptyList(),
    val previewLoading: Boolean = false,
    val previewError: String? = null,
    val exportJobs: List<ExportJobUiState> = emptyList(),
    val kindleDeviceStatus: KindleDeviceStatus = KindleDeviceStatus.Disconnected,
    val kindleCopyStates: Map<String, KindleCopyUiState> = emptyMap(),
    val activeExportJobId: String? = null,
    val showExportsPopover: Boolean = false,
    val showCloseWithExportsWarning: Boolean = false,
    val closeWindowRequested: Boolean = false,
    val exportOutputDirectory: String = "",
    val showExportProgress: Boolean = false,
    val exportStatus: ExportUiStatus? = null,
    val exportTitle: String? = null,
    val exportParts: List<FilePart> = emptyList(),
    val exportPartIndex: Int = 0,
    val exportPageIndex: Int = 0,
    val exportPageTotal: Int = 0,
    val exportCurrentPage: Int = 0,
    val exportTotalPages: Int = 0,
    val exportMessage: String? = null,
    val exportError: String? = null,
    val exportWarnings: List<String> = emptyList(),
    val filesWritten: List<String> = emptyList(),
    val showSettings: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val chaptersPerFile: Int = 10,
    val cropPageMargins: Boolean = true,
    val route: ExportRoute = ExportRoute.SEND_TO_KINDLE,
    val kindleModel: KindleModel = KindlePresets.default,
    val outputDirectory: String = "~/Downloads/Shiori",
    val calibreAvailable: Boolean = false,
    val calibreHelpText: String? = null,
    val sortAscending: Boolean = true,
    val synopsisExpanded: Boolean = false,
    val section: AppSection = AppSection.BROWSE,
    val downloadedMangaCount: Int = 0,
    val readerTwoPages: Boolean = false,
    val readerRightToLeft: Boolean = true,
    /** Off: the reader takes over the main window. On: it opens in a window of its own. */
    val readerOwnWindow: Boolean = false,
    val downloadsDirectory: String = "~/Documents/Shiori",
    val library: LibraryState = LibraryState(),
    val downloadJobs: List<DownloadJob> = emptyList(),
    /** Saved chapters of [selectedManga]. */
    val savedChapterIds: Set<String> = emptySet(),
    val rightPaneMode: RightPaneMode = RightPaneMode.EXPORT,
    val keepChaptersAfterExport: Boolean = true,
    val shelfSelectedMangaId: String? = null,
    /** Set while [selectedManga] and [chapters] hold a manga opened from the Downloads shelf. */
    val openedSavedMangaId: String? = null,
    val reader: ReaderRequest? = null,
)

sealed interface WorkbenchEvent {
    data object Refresh : WorkbenchEvent
    data class SelectSource(val sourceId: String) : WorkbenchEvent
    data class SearchChanged(val query: String) : WorkbenchEvent
    data object SubmitSearch : WorkbenchEvent
    data class SetBrowseMode(val mode: BrowseMode) : WorkbenchEvent
    data object LoadMore : WorkbenchEvent
    data class LoadRemoteImage(
        val imageUrl: String,
        val maxWidthPx: Int = 176,
        val maxHeightPx: Int = 248,
        val sourceIcon: Boolean = false,
    ) : WorkbenchEvent
    data class ReleaseRemoteImage(val imageUrl: String) : WorkbenchEvent
    data class LoadMangaMetadata(val mangaId: String) : WorkbenchEvent
    data class ReleaseMangaMetadata(val mangaId: String) : WorkbenchEvent
    data class LoadMangaChapterCount(val mangaId: String) : WorkbenchEvent
    data class ReleaseMangaChapterCount(val mangaId: String) : WorkbenchEvent
    data class OpenManga(val mangaId: String) : WorkbenchEvent
    data object BackToBrowse : WorkbenchEvent
    data class ToggleChapter(val chapterId: String) : WorkbenchEvent
    data object SelectAll : WorkbenchEvent
    data object SelectNone : WorkbenchEvent
    data object OpenRangeDialog : WorkbenchEvent
    data object CloseRangeDialog : WorkbenchEvent
    data class RangeFromChanged(val value: String) : WorkbenchEvent
    data class RangeToChanged(val value: String) : WorkbenchEvent
    data object ApplyRange : WorkbenchEvent
    data object ToggleSort : WorkbenchEvent
    data class SetChaptersPerFile(val value: Int) : WorkbenchEvent
    data class SetCropPageMargins(val enabled: Boolean) : WorkbenchEvent
    data class SetRoute(val route: ExportRoute) : WorkbenchEvent
    data class SetKindleModel(val modelId: String) : WorkbenchEvent
    data object OpenRepositoryManager : WorkbenchEvent
    data object CloseRepositoryManager : WorkbenchEvent
    data class RepositoryUrlChanged(val value: String) : WorkbenchEvent
    data object AddRepository : WorkbenchEvent
    data object ConfirmAddRepository : WorkbenchEvent
    data object CancelAddRepository : WorkbenchEvent
    data class RemoveRepository(val repositoryId: String) : WorkbenchEvent
    data class SetLanguageFilter(val language: String) : WorkbenchEvent
    data class ExtensionSearchChanged(val query: String) : WorkbenchEvent
    data class SetExtensionStatus(val extensionId: String, val status: ExtensionStatus) : WorkbenchEvent
    data object OpenExportAppearance : WorkbenchEvent
    data object CloseExportAppearance : WorkbenchEvent
    data class SetExportAppearance(val appearance: ExportAppearance) : WorkbenchEvent
    data class LoadExportCover(val chapterId: String, val force: Boolean = false) : WorkbenchEvent
    data object OpenPreview : WorkbenchEvent
    data object ClosePreview : WorkbenchEvent
    data class MovePreviewPage(val delta: Int) : WorkbenchEvent
    data object ChooseOutputFolder : WorkbenchEvent
    data object StartExport : WorkbenchEvent
    data object CancelExport : WorkbenchEvent
    data object RunExportInBackground : WorkbenchEvent
    data object CloseExportProgress : WorkbenchEvent
    data object ToggleExportsPopover : WorkbenchEvent
    data object RefreshKindleDevice : WorkbenchEvent
    data object EjectKindle : WorkbenchEvent
    data object RetryKindleConnection : WorkbenchEvent
    data class CopyJobToKindle(val jobId: String) : WorkbenchEvent
    data class CancelKindleCopy(val jobId: String) : WorkbenchEvent
    data class OpenExportJobDialog(val jobId: String) : WorkbenchEvent
    data class CancelExportJob(val jobId: String) : WorkbenchEvent
    data class RetryExportJob(val jobId: String) : WorkbenchEvent
    data class DismissExportJob(val jobId: String) : WorkbenchEvent
    data class ShowExportJobInFolder(val jobId: String) : WorkbenchEvent
    data object RequestWindowClose : WorkbenchEvent
    data object KeepExportsRunning : WorkbenchEvent
    data object CancelExportsAndQuit : WorkbenchEvent
    data object ShowInFolder : WorkbenchEvent
    data object OpenSettings : WorkbenchEvent
    data object CloseSettings : WorkbenchEvent
    data class SetThemePreference(val preference: ThemePreference) : WorkbenchEvent
    data object Retry : WorkbenchEvent
    data object ToggleSynopsis : WorkbenchEvent
    data class SetSection(val section: AppSection) : WorkbenchEvent
    data class SetReaderTwoPages(val enabled: Boolean) : WorkbenchEvent
    data class SetReaderRightToLeft(val enabled: Boolean) : WorkbenchEvent
    data class SetReaderOwnWindow(val enabled: Boolean) : WorkbenchEvent
    data object ShowDownloadsFolder : WorkbenchEvent
    data class SetRightPaneMode(val mode: RightPaneMode) : WorkbenchEvent
    /** Saves the selected chapters of the open manga to the library. */
    data object DownloadSelectedChapters : WorkbenchEvent
    data class CancelDownload(val jobId: String) : WorkbenchEvent
    data class DismissDownload(val jobId: String) : WorkbenchEvent
    /** Opens the reader window. A null [chapterId] starts at the first chapter. */
    data class OpenReader(val mangaId: String, val chapterId: String? = null) : WorkbenchEvent
    data object CloseReader : WorkbenchEvent
    data class SelectShelfManga(val mangaId: String?) : WorkbenchEvent
    /** Loads a saved manga and its saved chapters into selectedManga/chapters, all selected. Works offline. */
    data class OpenSavedManga(val mangaId: String) : WorkbenchEvent
    data object CloseSavedManga : WorkbenchEvent
    data class RemoveSavedManga(val mangaId: String) : WorkbenchEvent
    data class DownloadMissingChapters(val mangaId: String) : WorkbenchEvent
    /** Saves these chapters of a manga to the library. The manga does not have to be the open one. */
    data class DownloadChapters(val mangaId: String, val chapterIds: List<String>) : WorkbenchEvent
    /** Shows the manga's folder in the file manager. Null means the open manga. */
    data class ShowMangaFolder(val mangaId: String? = null) : WorkbenchEvent
    data class SetKeepChaptersAfterExport(val enabled: Boolean) : WorkbenchEvent
}
