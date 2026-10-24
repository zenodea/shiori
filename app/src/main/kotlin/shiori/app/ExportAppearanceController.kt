package shiori.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import shiori.app.ui.WorkbenchUiState
import shiori.core.MangaSourceEngine
import shiori.core.Page
import java.util.concurrent.atomic.AtomicLong

/** Raw source is kept only while the editor is open; text edits never refetch it. */
data class CoverPreviewSource(val bytes: ByteArray, val mangaCover: Boolean, val notice: String? = null)

internal class ExportAppearanceController(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<WorkbenchUiState>,
    private val engine: MangaSourceEngine,
    private val demoCover: (() -> ByteArray)? = null,
) {
    private var job: Job? = null
    private val generation = AtomicLong()

    fun open() {
        if (state.value.selectedManga == null) return
        state.update { it.copy(showExportAppearance = true) }
    }

    fun close() {
        generation.incrementAndGet()
        job?.cancel()
        state.update { it.copy(showExportAppearance = false, coverPreviewSource = null, coverPreviewLoading = false, coverPreviewError = null) }
    }

    fun load(chapterId: String, force: Boolean = false) {
        val snapshot = state.value
        val manga = snapshot.selectedManga ?: return
        if (!snapshot.showExportAppearance) return
        // The same manga cover is shared by every part. Fallback chapter pages are not.
        if (!force && snapshot.coverPreviewSource?.mangaCover == true) return
        val token = generation.incrementAndGet()
        job?.cancel()
        state.update { it.copy(coverPreviewSource = null, coverPreviewLoading = true, coverPreviewError = null) }
        job = scope.launch {
            try {
                val source = if (demoCover != null) CoverPreviewSource(demoCover.invoke(), true) else {
                    val cover = manga.coverUrl?.takeIf(String::isNotBlank)?.let { url ->
                        try { engine.fetchPageImage(Page(-1, url)) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { null }
                    }
                    if (cover != null) CoverPreviewSource(cover, true) else {
                        require(chapterId.isNotEmpty()) { "Select a chapter to preview its cover." }
                        val page = engine.pages(chapterId).minByOrNull(Page::index)
                            ?: error("The selected chapter has no pages.")
                        CoverPreviewSource(engine.fetchPageImage(page), false, "Cover unavailable — using this part’s first page.")
                    }
                }
                ensureActive()
                state.update {
                    if (generation.get() == token && it.showExportAppearance) it.copy(coverPreviewSource = source, coverPreviewLoading = false) else it
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.update {
                    if (generation.get() == token && it.showExportAppearance) {
                        it.copy(coverPreviewLoading = false, coverPreviewError = error.message ?: "Could not load cover preview.")
                    } else it
                }
            }
        }
    }
}
