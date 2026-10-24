package shiori.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import shiori.app.fake.FakeMangaSourceEngine
import shiori.app.ui.ExtensionItem
import shiori.app.ui.ExtensionStatus
import shiori.app.ui.RepositoryItem
import shiori.app.ui.ThemePreference
import shiori.app.ui.WorkbenchScreen
import shiori.app.ui.WorkbenchUiState
import shiori.core.KindlePresets
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renders deterministic previews when SHIORI_SCREENSHOTS points to an output directory. */
internal fun renderWorkbenchScreenshots(outputDirectory: File) {
    outputDirectory.mkdirs()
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
            status = if (item.id == "kumo") ExtensionStatus.UPDATE_AVAILABLE else ExtensionStatus.INSTALLED,
        )
    }

    fun state(theme: ThemePreference, showManga: Boolean = false) = WorkbenchUiState(
        sources = sources,
        selectedSourceId = source.id,
        mangaResults = mangaResults,
        selectedManga = manga.takeIf { showManga },
        chapters = if (showManga) chapters else emptyList(),
        selectedChapterIds = if (showManga) chapters.take(30).map { it.id }.toSet() else emptySet(),
        repositories = repositories,
        extensions = extensions,
        themePreference = theme,
        kindleModel = KindlePresets.default,
    )

    fun render(
        state: WorkbenchUiState,
        width: Int,
        height: Int,
        target: File,
        kindlePickerInitiallyExpanded: Boolean = false,
    ) {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            WorkbenchScreen(
                state = state,
                onEvent = {},
                kindlePickerInitiallyExpanded = kindlePickerInitiallyExpanded,
            )
        }
        try {
            scene.render(0L)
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
        auditDirectory?.let { audit ->
            render(browse.copy(isLoading = true), 1280, 820, File(audit, "browse-loading-${theme.name.lowercase()}.png"))
            render(browse.copy(isLoading = true, isLoadingSource = true, mangaResults = emptyList()), 1280, 820, File(audit, "source-loading-${theme.name.lowercase()}.png"))
            render(browse.copy(isLoading = true, mangaResults = emptyList()), 1280, 820, File(audit, "empty-search-loading-${theme.name.lowercase()}.png"))
            render(browse.copy(showPreview = true), 1280, 820, File(audit, "preview-${theme.name.lowercase()}.png"))
            render(browse.copy(showSettings = true), 1280, 820, File(audit, "settings-${theme.name.lowercase()}.png"))
            render(browse.copy(showRepositoryManager = true), 1280, 820, File(audit, "repositories-${theme.name.lowercase()}.png"))
            render(browse, 1000, 1600, File(audit, "narrow-${theme.name.lowercase()}.png"))
            render(state(theme, showManga = true), 1000, 1600, File(audit, "narrow-detail-${theme.name.lowercase()}.png"))
        }
    }
}
