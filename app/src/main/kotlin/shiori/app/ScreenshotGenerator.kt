package shiori.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import shiori.app.device.KindleDevice
import shiori.app.device.KindleDeviceStatus
import shiori.app.device.MtpCliToolsLocator
import shiori.app.device.MtpDeviceHolder
import shiori.app.device.deviceBusyMessage
import shiori.app.fake.FakeMangaSourceEngine
import shiori.app.ui.ExtensionItem
import shiori.app.ui.ExtensionStatus
import shiori.app.ui.ExportJobFile
import shiori.app.ui.ExportJobUiState
import shiori.app.ui.ExportUiStatus
import shiori.app.ui.KindleCopyStatus
import shiori.app.ui.KindleCopyUiState
import shiori.app.ui.RepositoryItem
import shiori.app.ui.ThemePreference
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchScreen
import shiori.app.ui.WorkbenchUiState
import shiori.engine.EngineState
import shiori.engine.SuwayomiEngine
import shiori.engine.SuwayomiEngineConfig
import shiori.engine.defaultShioriAppDataDirectory
import shiori.core.ExportPlan
import shiori.core.KindlePresets
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders deterministic previews when SHIORI_SCREENSHOTS points to an output directory. */
internal fun renderWorkbenchScreenshots(outputDirectory: File) {
    outputDirectory.mkdirs()
    if (System.getenv("SHIORI_REAL_SCREENSHOTS") == "1") {
        renderRealWorkbenchScreenshots(outputDirectory)
        return
    }
    val auditDirectory = System.getenv("SHIORI_AUDIT_SCREENSHOTS")?.let(::File)
        ?.also(File::mkdirs)
    val engine = FakeMangaSourceEngine()
    val sources = engine.sources()
    val source = sources.first()
    val manga = runBlocking { engine.details("lanterns") }
    val chapters = runBlocking { engine.chapters(manga.id) }
    val mangaResults = runBlocking { engine.popular(source.id, page = 0) }
    val repositories = sources.map { item ->
        RepositoryItem(
            id = "repo-${item.id}",
            name = "${item.name} repository",
            url = "https://extensions.example/${item.id}.json",
            sourceId = item.id,
        )
    }
    val extensions = sources.map { item ->
        ExtensionItem(
            id = "ext-${item.id}",
            name = item.name,
            language = item.lang,
            repositoryId = "repo-${item.id}",
            sourceId = item.id,
            status = if (item.id == "mangafox") ExtensionStatus.UPDATE_AVAILABLE else ExtensionStatus.INSTALLED,
        )
    }

    val coverBitmaps = (mangaResults + manga).mapNotNull { it.coverUrl }.associateWith { url ->
        org.jetbrains.skia.Image.makeFromEncoded(shiori.app.fake.demoCoverBytesForUrl(url)).toComposeImageBitmap()
    }
    val sourceIconBitmaps = sources.mapNotNull { item ->
        val url = item.iconUrl ?: return@mapNotNull null
        shiori.app.fake.demoSourceIconBytes(url)?.let { url to org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() }
    }.toMap()

    fun state(theme: ThemePreference, showManga: Boolean = false) = WorkbenchUiState(
        sources = sources,
        selectedSourceId = source.id,
        mangaResults = mangaResults,
        mangaChapterCounts = mangaResults.associate { it.id to runBlocking { engine.chapters(it.id).size } },
        selectedManga = manga.takeIf { showManga },
        chapters = if (showManga) chapters else emptyList(),
        selectedChapterIds = if (showManga) chapters.take(30).map { it.id }.toSet() else emptySet(),
        repositories = repositories,
        extensions = extensions,
        themePreference = theme,
        engineState = EngineState.Ready("fake://local"),
        isFakeMode = true,
        kindleDeviceStatus = KindleDeviceStatus.Connected(
            KindleDevice.MassStorage("Demo Kindle", java.nio.file.Path.of("/demo/Kindle/documents")),
        ),
        kindleModel = KindlePresets.default,
        remoteImages = coverBitmaps + sourceIconBitmaps,
    )

    fun render(
        state: WorkbenchUiState,
        width: Int,
        height: Int,
        target: File,
        kindlePickerInitiallyExpanded: Boolean = false,
        sourceLanguagePickerInitiallyExpanded: Boolean = false,
        hoverMangaCard: Boolean = false,
    ) {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            WorkbenchScreen(
                state = state,
                onEvent = {},
                kindlePickerInitiallyExpanded = kindlePickerInitiallyExpanded,
                sourceLanguagePickerInitiallyExpanded = sourceLanguagePickerInitiallyExpanded,
                forceReducedMotion = true,
            )
        }
        try {
            scene.render(0L).use { first ->
                if (auditDirectory != null && (kindlePickerInitiallyExpanded || sourceLanguagePickerInitiallyExpanded || state.showExportsPopover)) {
                    first.encodeToData(EncodedImageFormat.PNG)?.bytes?.let { File(auditDirectory, "first-${target.name}").writeBytes(it) }
                }
            }
            if (state.showExportAppearance) {
                repeat(30) { frame ->
                    Thread.sleep(20)
                    scene.render(16_666_667L * (frame + 1)).close()
                }
            }
            if (hoverMangaCard) {
                scene.sendPointerEvent(PointerEventType.Move, Offset(350f, 210f))
                repeat(20) { scene.render(100_000_000L + it * 16_666_667L).close() }
            }
            scene.render(500_000_000L).encodeToData(EncodedImageFormat.PNG)?.bytes?.let(target::writeBytes)
                ?: error("Skia did not encode ${target.name}")
        } finally {
            scene.close()
        }
    }

    listOf(ThemePreference.LIGHT to "light.png", ThemePreference.DARK to "dark.png").forEach { (theme, filename) ->
        val browse = state(theme)
        render(browse, 1280, 820, File(outputDirectory, filename))
        render(
            browse,
            1280,
            820,
            File(outputDirectory, "kindle-dropdown-${theme.name.lowercase()}.png"),
            kindlePickerInitiallyExpanded = true,
        )
        render(browse, 1280, 820, File(outputDirectory, "source-language-menu-${theme.name.lowercase()}.png"), sourceLanguagePickerInitiallyExpanded = true)
        render(state(theme, showManga = true).copy(chaptersPerFile = 1), 1280, 820, File(outputDirectory, "detail-${theme.name.lowercase()}.png"))
        auditDirectory?.let { audit ->
            val appearanceState = state(theme, showManga = true).copy(
                showExportAppearance = true,
                appearance = shiori.core.ExportAppearance(title = "Paper Lanterns", coverLabelEnabled = true),
                coverPreviewSource = CoverPreviewSource(shiori.app.fake.demoCoverBytes(), true),
            )
            render(appearanceState, 1280, 820, File(audit, "export-cover-${theme.name.lowercase()}.png"))
            render(appearanceState.copy(appearance = appearanceState.appearance.copy(coverLabelEnabled = false)), 1280, 820, File(audit, "export-cover-off-${theme.name.lowercase()}.png"))
            render(appearanceState, 1000, 560, File(audit, "export-cover-short-${theme.name.lowercase()}.png"))
            render(browse.copy(mangaChapterCounts = emptyMap()), 1280, 820, File(audit, "chapter-count-skeleton-${theme.name.lowercase()}.png"))
            render(browse.copy(showRepositoryManager = true, repositoriesLoading = true), 1280, 820, File(audit, "extensions-loading-${theme.name.lowercase()}.png"))
            render(browse.copy(showExportsPopover = true), 1280, 820, File(audit, "exports-empty-${theme.name.lowercase()}.png"))
            render(browse.copy(mangaResults = mangaResults.take(2), canLoadMore = true, isLoading = true), 1280, 820, File(audit, "load-more-${theme.name.lowercase()}.png"))
            render(browse.copy(isLoading = true, loadingMangaId = mangaResults.firstOrNull()?.id), 1280, 820, File(audit, "browse-loading-${theme.name.lowercase()}.png"))
            render(browse.copy(isLoading = true, isLoadingSource = true, mangaResults = emptyList()), 1280, 820, File(audit, "source-loading-${theme.name.lowercase()}.png"))
            render(browse.copy(isLoading = true, mangaResults = emptyList()), 1280, 820, File(audit, "empty-search-loading-${theme.name.lowercase()}.png"))
            render(browse.copy(showPreview = true), 1280, 820, File(audit, "preview-${theme.name.lowercase()}.png"))
            render(
                state(theme, showManga = true).copy(
                    showExportProgress = true,
                    exportStatus = ExportUiStatus.RUNNING,
                    exportParts = ExportPlan.planParts(chapters, 16),
                    exportCurrentPage = 12,
                    exportTotalPages = 73,
                    exportPageIndex = 12,
                    exportPageTotal = 73,
                    exportMessage = "Processed Chapter 3, page 12/25",
                ),
                1280,
                820,
                File(audit, "export-progress-${theme.name.lowercase()}.png"),
            )
            val sampleParts = ExportPlan.planParts(chapters.take(6), 2)
            val kindleJob = ExportJobUiState(
                "kindle-copy",
                manga.id,
                manga.title,
                ExportUiStatus.COMPLETE,
                "~/Documents/Shiori Exports",
                files = listOf(ExportJobFile("Part 01.azw3", 8L * 1024 * 1024), ExportJobFile("Part 02.azw3", 11L * 1024 * 1024)),
            )
            val sampleJobs = listOf(
                ExportJobUiState("running", manga.id, manga.title, ExportUiStatus.RUNNING, "~/Documents/Shiori Exports", partIndex = 2, partCount = sampleParts.size, completedPages = 12, totalPages = 73, parts = sampleParts, message = "Processing Chapter 3, page 12/25"),
                ExportJobUiState("queued", "moonlit-platform", "Moonlit Platform", ExportUiStatus.QUEUED, "~/Documents/Shiori Exports", partCount = 2, parts = sampleParts, message = "Waiting for an export slot"),
                ExportJobUiState("complete", "glass-garden", "The Glass Garden", ExportUiStatus.COMPLETE, "~/Documents/Shiori Exports", files = listOf(ExportJobFile("Part 01.epub", 8L * 1024 * 1024), ExportJobFile("Part 02.epub", 11L * 1024 * 1024))),
                ExportJobUiState("failed", "winter-post", "Winter Post", ExportUiStatus.FAILED, "~/Documents/Shiori Exports", error = "The source stopped responding."),
                kindleJob,
            )
            render(browse.copy(exportJobs = sampleJobs, showExportsPopover = true), 1280, 820, File(audit, "exports-popover-${theme.name.lowercase()}.png"))
            render(
                browse.copy(exportJobs = listOf(kindleJob), showExportsPopover = true),
                1280,
                820,
                File(audit, "exports-popover-kindle-ready-${theme.name.lowercase()}.png"),
            )
            val kindleProgress = KindleCopyUiState(
                status = KindleCopyStatus.COPYING,
                completedFiles = 1,
                totalFiles = 2,
                currentFileName = "Part 02.azw3",
                fileProgress = 0.42,
            )
            render(
                browse.copy(
                    exportJobs = listOf(kindleJob),
                    kindleCopyStates = mapOf(kindleJob.id to kindleProgress),
                    showExportsPopover = true,
                ),
                1280,
                820,
                File(audit, "exports-popover-kindle-progress-${theme.name.lowercase()}.png"),
            )
            render(
                state(theme, showManga = true).copy(
                    exportJobs = listOf(kindleJob),
                    activeExportJobId = kindleJob.id,
                    showExportProgress = true,
                    exportStatus = ExportUiStatus.COMPLETE,
                    exportTitle = kindleJob.mangaTitle,
                    exportOutputDirectory = kindleJob.outputDirectory,
                    filesWritten = kindleJob.files.map { "${it.name} · ${it.sizeBytes / (1024 * 1024)} MB" },
                    kindleCopyStates = mapOf(kindleJob.id to kindleProgress),
                ),
                1280,
                820,
                File(audit, "export-complete-kindle-progress-${theme.name.lowercase()}.png"),
            )
            val busyCopyError = deviceBusyMessage(MtpDeviceHolder(314, "ptpcamerad"))
            val missingLibmtpHelp = MtpCliToolsLocator().helpText()
            listOf(
                "busy" to (busyCopyError to KindleDeviceStatus.Unavailable(busyCopyError)),
                "missing-libmtp" to (missingLibmtpHelp to KindleDeviceStatus.Unavailable(missingLibmtpHelp)),
            ).forEach { (caseName, errorAndDevice) ->
                val (message, deviceStatus) = errorAndDevice
                render(
                    state(theme, showManga = true).copy(
                        kindleDeviceStatus = deviceStatus,
                        exportJobs = listOf(kindleJob),
                        activeExportJobId = kindleJob.id,
                        showExportProgress = true,
                        exportStatus = ExportUiStatus.COMPLETE,
                        exportTitle = kindleJob.mangaTitle,
                        exportOutputDirectory = kindleJob.outputDirectory,
                        filesWritten = kindleJob.files.map { "${it.name} · ${it.sizeBytes / (1024 * 1024)} MB" },
                        kindleCopyStates = mapOf(kindleJob.id to KindleCopyUiState(
                            status = KindleCopyStatus.FAILED,
                            totalFiles = kindleJob.files.size,
                            error = message,
                        )),
                    ),
                    1280,
                    820,
                    File(audit, "export-complete-kindle-$caseName-${theme.name.lowercase()}.png"),
                )
            }
            render(browse.copy(showCloseWithExportsWarning = true), 1280, 820, File(audit, "exports-quit-warning-${theme.name.lowercase()}.png"))
            render(browse.copy(showSettings = true), 1280, 820, File(audit, "settings-${theme.name.lowercase()}.png"))
            listOf(740, 560).forEach { paneHeight ->
                val exportState = state(theme, showManga = true).copy(
                    chaptersPerFile = 1,
                    outputDirectory = "~/Documents/Manga exports/Series with a very long title/Volumes/Ready for my Kindle",
                )
                val paneScene = ImageComposeScene(width = 320, height = paneHeight, density = Density(1f)) {
                    shiori.app.ui.ShioriTheme(darkTheme = theme == ThemePreference.DARK) {
                        shiori.app.ui.GroupedExportPane(exportState, {}, Modifier.fillMaxSize().background(shiori.app.ui.LocalShioriPalette.current.bg))
                    }
                }
                try {
                    paneScene.render(0L).close()
                    paneScene.render(500_000_000L).use { image ->
                        image.encodeToData(EncodedImageFormat.PNG)?.use { data ->
                            File(audit, "export-grouped-$paneHeight-${theme.name.lowercase()}.png").writeBytes(data.bytes)
                        }
                    }
                } finally { paneScene.close() }
            }
            val catalog = browse.copy(
                showRepositoryManager = true,
                extensions = List(140) { index -> extensions.first().copy(id = "audit-$index", name = "Source ${index + 1}", status = ExtensionStatus.AVAILABLE) },
            )
            render(catalog, 1280, 820, File(audit, "repositories-${theme.name.lowercase()}.png"))
            render(catalog, 1512, 818, File(audit, "repositories-wide-${theme.name.lowercase()}.png"))
            render(catalog, 1000, 640, File(audit, "repositories-short-${theme.name.lowercase()}.png"))
            render(browse.copy(showPreview = true), 1000, 640, File(audit, "preview-short-${theme.name.lowercase()}.png"))
            val localizedSources = listOf("en", "ja", "es", "pt-br", "zh-hans", "all").map { language ->
                source.copy(id = "audit-$language", lang = language)
            }
            render(browse.copy(sources = localizedSources, selectedSourceId = "audit-en"), 1280, 820, File(audit, "language-options-${theme.name.lowercase()}.png"), sourceLanguagePickerInitiallyExpanded = true)
            render(browse.copy(sources = localizedSources, selectedSourceId = "audit-zh-hans"), 1280, 820, File(audit, "language-long-code-${theme.name.lowercase()}.png"), sourceLanguagePickerInitiallyExpanded = true)
            render(browse, 1280, 820, File(audit, "card-hover-${theme.name.lowercase()}.png"), hoverMangaCard = true)
            render(browse, 1000, 1600, File(audit, "narrow-${theme.name.lowercase()}.png"))
            render(state(theme, showManga = true), 1000, 1600, File(audit, "narrow-detail-${theme.name.lowercase()}.png"))
        }
    }
}

private fun renderRealWorkbenchScreenshots(outputDirectory: File) {
    val engine = SuwayomiEngine(
        SuwayomiEngineConfig(
            appDataDirectory = defaultShioriAppDataDirectory(),
            jarOverride = System.getenv("SHIORI_SUWAYOMI_JAR")?.takeIf(String::isNotBlank)?.let(java.nio.file.Path::of),
        ),
    )
    val holder = WorkbenchStateHolder(engine = engine)
    try {
        val engineReady = runBlocking {
            withTimeout(120_000) { holder.state.first { it.engineState is EngineState.Ready } }
        }
        if (engineReady.sources.none { !it.name.equals("Local", ignoreCase = true) && !it.name.equals("Local source", ignoreCase = true) }) {
            check(!System.getenv("SHIORI_DATA_DIR").isNullOrBlank()) {
                "No installed sources. Set SHIORI_DATA_DIR to an isolated path before installing test extensions."
            }
            holder.onEvent(WorkbenchEvent.OpenRepositoryManager)
            runBlocking {
                withTimeout(90_000) { holder.state.first { it.repositoriesLoading } }
                withTimeout(90_000) { holder.state.first { !it.repositoriesLoading } }
            }
            if (holder.state.value.repositories.none { it.name.equals("Keiyoushi", ignoreCase = true) }) {
                holder.onEvent(WorkbenchEvent.RepositoryUrlChanged("https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json"))
                holder.onEvent(WorkbenchEvent.AddRepository)
                check(holder.state.value.showRepositoryTrustWarning) { "The isolated source repository trust prompt was not shown" }
                holder.onEvent(WorkbenchEvent.ConfirmAddRepository)
                runBlocking {
                    withTimeout(240_000) {
                        holder.state.first { state -> !state.repositoriesLoading && state.repositories.any { it.name.equals("Keiyoushi", ignoreCase = true) } }
                    }
                }
            }
            val mangaDex = holder.state.value.extensions.firstOrNull { it.name.equals("MangaDex", ignoreCase = true) }
                ?: error("The Keiyoushi catalog did not expose MangaDex")
            if (mangaDex.status != ExtensionStatus.INSTALLED) {
                holder.onEvent(WorkbenchEvent.SetExtensionStatus(mangaDex.id, ExtensionStatus.AVAILABLE))
                runBlocking {
                    withTimeout(300_000) {
                        holder.state.first { state -> state.busyExtensionId == null && state.sources.any { it.name.equals("MangaDex", ignoreCase = true) && it.lang.equals("en", ignoreCase = true) } }
                    }
                }
            }
            holder.onEvent(WorkbenchEvent.CloseRepositoryManager)
        }
        if (System.getenv("SHIORI_AUDIT_INSTALL_MANGAFOX") == "1") {
            holder.onEvent(WorkbenchEvent.OpenRepositoryManager)
            runBlocking {
                withTimeout(90_000) { holder.state.first { it.repositoriesLoading } }
                withTimeout(90_000) { holder.state.first { !it.repositoriesLoading } }
            }
            val mangaFox = holder.state.value.extensions.firstOrNull { it.name.contains("MangaFox", ignoreCase = true) }
                ?: error("The Keiyoushi catalog did not expose MangaFox")
            if (mangaFox.status != ExtensionStatus.INSTALLED) {
                holder.onEvent(WorkbenchEvent.SetExtensionStatus(mangaFox.id, mangaFox.status))
                runBlocking {
                    withTimeout(300_000) {
                        holder.state.first { state -> state.busyExtensionId == null && state.sources.any { it.name.contains("MangaFox", ignoreCase = true) } }
                    }
                }
            }
            holder.onEvent(WorkbenchEvent.CloseRepositoryManager)
        }
        val mangaDexEnglishSource = holder.state.value.sources.firstOrNull {
            it.name.equals("MangaDex", ignoreCase = true) && it.lang.equals("en", ignoreCase = true)
        } ?: error("MangaDex English source is missing after isolated setup")
        if (holder.state.value.selectedSourceId != mangaDexEnglishSource.id) {
            holder.onEvent(WorkbenchEvent.SelectSource(mangaDexEnglishSource.id))
        }
        val initial = runBlocking {
            withTimeout(300_000) {
                holder.state.first { state ->
                    state.engineState is EngineState.Ready &&
                        state.sources.any { it.name.equals("MangaDex", ignoreCase = true) && it.lang.equals("en", ignoreCase = true) } &&
                        !state.isLoading && state.mangaResults.isNotEmpty()
                }
            }
        }
        if (System.getenv("SHIORI_AUDIT_INSTALL_MANGAFOX") == "1") {
            val visibleGroups = initial.sources
                .filterNot { source ->
                    source.name.equals("Local", ignoreCase = true) || source.name.equals("Local source", ignoreCase = true) ||
                        source.extensionPackageName?.endsWith(".source.local", ignoreCase = true) == true
                }
                .groupBy { "${it.extensionPackageName.orEmpty().lowercase()}|${it.name.trim().lowercase()}" }
            val displayedNames = visibleGroups.values.map { variants -> variants.first().name }.toSet()
            check(displayedNames.size == 2 && displayedNames.any { it.equals("MangaDex", ignoreCase = true) } && displayedNames.any { it.equals("MangaFox", ignoreCase = true) }) {
                "Expected exactly MangaDex and MangaFox source rows, got: ${displayedNames.sorted()}"
            }
        }
        val sourceIconUrls = initial.sources.mapNotNull { it.iconUrl }.distinct()
        val imageUrls = (sourceIconUrls + initial.mangaResults.take(8).mapNotNull { it.coverUrl }).distinct()
        imageUrls.forEach { holder.onEvent(WorkbenchEvent.LoadRemoteImage(it)) }
        runBlocking {
            withTimeout(90_000) {
                holder.state.first { state -> imageUrls.all { it in state.remoteImages || it in state.failedImageUrls } }
            }
        }
        val state = holder.state.value
        check(sourceIconUrls.any { it in state.remoteImages }) { "No real Suwayomi source avatars could be loaded" }
        fun render(
            renderState: WorkbenchUiState,
            theme: ThemePreference,
            filename: String,
            languageMenuExpanded: Boolean = false,
            kindlePickerExpanded: Boolean = false,
        ) {
            val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
                WorkbenchScreen(
                    state = renderState.copy(themePreference = theme),
                    onEvent = {},
                    sourceLanguagePickerInitiallyExpanded = languageMenuExpanded,
                    kindlePickerInitiallyExpanded = kindlePickerExpanded,
                )
            }
            try {
                scene.render(0L)
                scene.render(500_000_000L).encodeToData(EncodedImageFormat.PNG)?.bytes?.let {
                    File(outputDirectory, filename).writeBytes(it)
                } ?: error("Skia did not encode $filename")
            } finally {
                scene.close()
            }
        }
        if (System.getenv("SHIORI_METADATA_AUDIT") == "1") {
            val ids = holder.state.value.mangaResults.take(6).map { it.id }
            ids.forEach {
                holder.onEvent(WorkbenchEvent.LoadMangaMetadata(it))
                holder.onEvent(WorkbenchEvent.LoadMangaChapterCount(it))
            }
            runBlocking { withTimeout(120_000) { holder.state.first { state -> ids.none { it in state.loadingMangaMetadata || it in state.loadingMangaChapterCounts } } } }
            val counts = holder.state.value.mangaChapterCounts
            check(ids.all { it in counts }) { "Missing manga chapter counts: $counts" }
            println("METADATA_MANGA_COUNTS: $counts")
            val authors = holder.state.value.mangaResults.filter { it.id in ids && !it.author.isNullOrBlank() }
            check(authors.isNotEmpty()) { "No authors resolved for the real browse audit" }
            println("METADATA_AUTHORS: " + authors.joinToString { "${it.title}: ${it.author}" })
            ids.forEach {
                holder.onEvent(WorkbenchEvent.ReleaseMangaMetadata(it))
                holder.onEvent(WorkbenchEvent.ReleaseMangaChapterCount(it))
            }
        }
        val browseState = holder.state.value
        listOf(ThemePreference.LIGHT to "light-real.png", ThemePreference.DARK to "dark-real.png").forEach { (theme, filename) ->
            render(browseState, theme, filename)
            render(browseState, theme, filename.replace("-real.png", "-languages.png"), languageMenuExpanded = true)
            render(browseState, theme, filename.replace("-real.png", "-kindle.png"), kindlePickerExpanded = true)
            val loadingCardState = browseState.copy(isLoading = true, loadingMangaId = browseState.mangaResults.firstOrNull()?.id)
            render(loadingCardState, theme, filename.replace("-real.png", "-loading-card.png"))
        }
        val manga = browseState.mangaResults.firstOrNull { it.sourceId == browseState.selectedSourceId }
            ?: error("The selected English source has no manga to open")
        holder.onEvent(WorkbenchEvent.OpenManga(manga.id))
        val detailState = runBlocking {
            withTimeout(120_000) {
                holder.state.first { it.selectedManga?.id == manga.id && !it.isLoading }
            }
        }
        detailState.selectedManga?.coverUrl?.let { url ->
            if (url !in detailState.remoteImages) holder.onEvent(WorkbenchEvent.LoadRemoteImage(url))
            runBlocking { withTimeout(90_000) { holder.state.first { url in it.remoteImages || url in it.failedImageUrls } } }
        }
        val detailWithFiles = holder.state.value.copy(
            selectedChapterIds = holder.state.value.chapters.map { it.id }.toSet(),
            chaptersPerFile = 1,
        )
        listOf(ThemePreference.LIGHT to "light-detail.png", ThemePreference.DARK to "dark-detail.png").forEach { (theme, filename) ->
            render(detailWithFiles, theme, filename)
        }
    } finally {
        holder.close()
    }
}
