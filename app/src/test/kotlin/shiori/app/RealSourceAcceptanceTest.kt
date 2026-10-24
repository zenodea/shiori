package shiori.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import shiori.app.ui.ExportUiStatus
import shiori.app.ui.ThemePreference
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchScreen
import shiori.app.ui.WorkbenchUiState
import shiori.core.ExportAppearance
import shiori.engine.EngineState
import shiori.engine.SuwayomiEngine
import shiori.engine.SuwayomiEngineConfig
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Requires the isolated MangaDex data seeded by the packaged real-screenshot audit. */
@EnabledIfEnvironmentVariable(named = "SHIORI_APP_ACCEPTANCE", matches = "1")
class RealSourceAcceptanceTest {
    @Test
    fun `real controller previews pages and exports two MangaDex chapters`() = runBlocking {
        val root = Path.of(requireNotNull(System.getenv("SHIORI_ACCEPTANCE_ROOT"))).toRealPath()
        val temporaryRoots = listOf(Path.of("/tmp"), Path.of(System.getProperty("java.io.tmpdir")))
            .filter { Files.isDirectory(it) }.map { it.toRealPath() }
        require(temporaryRoots.any { root != it && root.startsWith(it) }) { "Acceptance requires an isolated temporary directory" }
        val data = root.resolve("data")
        require(Files.isDirectory(data)) { "Run the packaged real-screenshot audit in this isolated root first" }
        val output = root.resolve("exports")
        val settings = WorkbenchSettingsStore(root.resolve("acceptance-settings.json"))
        settings.save(WorkbenchSettings(chaptersPerFile = 2, outputDirectory = output.toString()))
        assertEquals(output.toString(), settings.load().outputDirectory)
        val java = Path.of(requireNotNull(System.getenv("SHIORI_ACCEPTANCE_JAVA")))
        require(Files.isExecutable(java)) { "Point SHIORI_ACCEPTANCE_JAVA at the packaged runtime's bin/java" }
        val engine = SuwayomiEngine(SuwayomiEngineConfig(appDataDirectory = data, javaExecutable = java))
        val holder = WorkbenchStateHolder(engine = engine, settingsStore = settings)
        suspend fun awaitState(predicate: (WorkbenchUiState) -> Boolean): WorkbenchUiState =
            withTimeout(180_000) { holder.state.first(predicate) }
        try {
            awaitState { it.engineState is EngineState.Ready && it.sources.isNotEmpty() }
            val english = holder.state.value.sources.first { it.name == "MangaDex" && it.lang == "en" }
            holder.onEvent(WorkbenchEvent.SelectSource(english.id))
            val browse = awaitState { !it.isLoading && (it.mangaResults.isNotEmpty() || it.error != null) }
            assertEquals(null, browse.error, browse.errorDetails)
            val manga = browse.mangaResults.first()
            holder.onEvent(WorkbenchEvent.OpenManga(manga.id))
            val details = awaitState { !it.isLoading && (it.selectedManga?.id == manga.id || it.error != null) }
            assertEquals(null, details.error, details.errorDetails)
            assertTrue(details.chapters.size >= 2, "Selected live manga must expose at least two chapters")
            val chapters = details.chapters.take(2)
            holder.onEvent(WorkbenchEvent.SelectNone)
            chapters.forEach { holder.onEvent(WorkbenchEvent.ToggleChapter(it.id)) }
            assertEquals(chapters.map { it.id }.toSet(), holder.state.value.selectedChapterIds)
            holder.onEvent(WorkbenchEvent.OpenPreview)
            val preview = awaitState { !it.previewLoading && (it.previewPages.isNotEmpty() || it.previewError != null) }
            assertEquals(null, preview.previewError)
            assertTrue(preview.previewPages.isNotEmpty())
            val image = assertNotNull(ImageIO.read(preview.previewPages.first().inputStream()))
            assertTrue(image.width > 0 && image.height > 0)
            Files.write(root.resolve("processed-preview.jpg"), preview.previewPages.first())
            render(preview, root, "preview")
            holder.onEvent(WorkbenchEvent.ClosePreview)
            val title = "Shiori acceptance"
            holder.onEvent(WorkbenchEvent.SetExportAppearance(ExportAppearance(title, true, "Part {part}")))
            holder.onEvent(WorkbenchEvent.StartExport)
            val finished = withTimeout(600_000) {
                holder.state.first { state -> state.exportJobs.any { it.status in setOf(ExportUiStatus.COMPLETE, ExportUiStatus.FAILED, ExportUiStatus.CANCELLED) } }
            }
            val job = finished.exportJobs.single()
            assertEquals(ExportUiStatus.COMPLETE, job.status, job.error)
            assertTrue(job.totalPages > 0)
            assertEquals(job.totalPages, job.completedPages)
            assertEquals(chapters.map { it.id }.toSet(), job.chapterPageCounts.keys)
            assertEquals(1, job.files.size, "Two selected chapters should fit in one EPUB for this fixture")
            val epub = output.resolve(job.files.single().name)
            assertTrue(epub.fileName.toString().endsWith(".epub"))
            assertTrue(Files.size(epub) > 0)
            ZipFile(epub.toFile()).use { zip ->
                assertEquals("application/epub+zip", zip.getInputStream(zip.getEntry("mimetype")).reader().readText())
                val parser = DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = true
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                }.newDocumentBuilder()
                val opf = zip.getInputStream(zip.getEntry("OEBPS/content.opf")).use(parser::parse)
                assertTrue(opf.getElementsByTagNameNS("http://purl.org/dc/elements/1.1/", "title").item(0).textContent.contains(title))
                val nav = zip.getInputStream(zip.getEntry("OEBPS/nav.xhtml")).use(parser::parse)
                assertEquals(2, nav.getElementsByTagNameNS("http://www.w3.org/1999/xhtml", "li").length)
                assertTrue(zip.getEntry("OEBPS/images/cover-image.jpg").size > 0)
                val coverPage = zip.getInputStream(zip.getEntry("OEBPS/cover.xhtml")).reader().readText()
                assertTrue(coverPage.contains("images/cover-image.jpg"))
            }
            render(finished, root, "complete")
            val report = "PASS: ${manga.title}; source=${english.name}/${english.lang}; chapters=${chapters.map { it.id }}; pages=${job.totalPages}; preview=${image.width}x${image.height}; epub=$epub; bytes=${Files.size(epub)}\n"
            Files.writeString(root.resolve("acceptance.txt"), report)
            println(report)
        } finally { holder.close() }
        Unit
    }

    private fun render(state: WorkbenchUiState, root: Path, name: String) {
        for (theme in listOf(ThemePreference.LIGHT, ThemePreference.DARK)) {
            val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
                WorkbenchScreen(state.copy(themePreference = theme), {})
            }
            try {
                scene.render(0L).close()
                scene.render(500_000_000L).use { image ->
                    image.encodeToData(EncodedImageFormat.PNG)!!.use { bytes ->
                        Files.write(root.resolve("$name-${theme.name.lowercase()}.png"), bytes.bytes)
                    }
                }
            } finally { scene.close() }
        }
    }
}
