package shiori.android.ui.manga

import shiori.android.design.motion.Motion
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.parts.Divider
import shiori.android.design.parts.Divider
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.reader.ChapterState
import shiori.core.Chapter

/** What the bar below the chapters offers. */
internal sealed interface Bulk {
    data object None : Bulk

    /** Nothing to do, and why. */
    data class Note(val text: String) : Bulk

    data class Rest(val chapters: List<Chapter>, val all: Boolean) : Bulk

    data class Chosen(val download: List<Chapter>, val delete: List<Chapter>) : Bulk

    data class Stop(val chapters: List<Chapter>) : Bulk
}

internal fun bulk(ui: MangaUi, selection: ChapterSelection, device: String): Bulk {
    if (ui.rows.isNullOrEmpty()) return Bulk.None
    if (selection.active) {
        val download = ui.chaptersThat(selection.ids) { it == ChapterState.Missing }
        val delete = ui.chaptersThat(selection.ids) { it == ChapterState.Saved }
        val running = ui.chaptersThat(selection.ids) { it == ChapterState.Queued || it is ChapterState.Downloading }
        return when {
            download.isNotEmpty() || delete.isNotEmpty() -> Bulk.Chosen(download, delete)
            running.isNotEmpty() -> Bulk.Stop(running)
            else -> Bulk.Note("Select chapters")
        }
    }
    return when {
        ui.onlySaved -> Bulk.None
        ui.missing.isNotEmpty() -> Bulk.Rest(ui.missing, all = ui.missing.size == ui.order.size)
        ui.activeCount > 0 -> Bulk.Note("Downloading ${chapterCount(ui.activeCount)}")
        else -> Bulk.Note("All chapters on $device")
    }
}

@Composable
internal fun BulkBar(
    ui: MangaUi,
    selection: ChapterSelection,
    onDownload: (List<Chapter>) -> Unit,
    onCancel: (List<Chapter>) -> Unit,
    onDelete: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(
        targetState = bulk(ui, selection, thisDevice()),
        contentKey = { it::class },
        transitionSpec = { stateChange(reduced) },
        label = "bulk",
        modifier = Modifier.animateContentSize(Motion.spec(Motion.FADE_MS)),
    ) { shown ->
        if (shown == Bulk.None) return@AnimatedContent
        Column(Modifier.fillMaxWidth()) {
            Divider()
            val padding = Modifier.fillMaxWidth().padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 16.dp)
            when (shown) {
                Bulk.None -> Unit
                is Bulk.Note -> SecondaryButton(shown.text, {}, padding, enabled = false)
                is Bulk.Rest -> SecondaryButton(
                    if (shown.all) "Download all ${shown.chapters.size}" else "Download the other ${shown.chapters.size}",
                    { onDownload(shown.chapters) }, padding, ShioriIcons.Download,
                )
                is Bulk.Stop -> SecondaryButton("Stop ${downloads(shown.chapters.size)}", { onCancel(shown.chapters) }, padding, ShioriIcons.Close)
                is Bulk.Chosen -> Chosen(shown, padding, onDownload, onDelete)
            }
        }
    }
}

private fun downloads(count: Int) = if (count == 1) "1 download" else "$count downloads"

@Composable
private fun Chosen(bulk: Bulk.Chosen, modifier: Modifier, onDownload: (List<Chapter>) -> Unit, onDelete: () -> Unit) {
    val both = bulk.download.isNotEmpty() && bulk.delete.isNotEmpty()
    val delete = @Composable { width: Modifier ->
        val count = bulk.delete.size
        SecondaryButton(if (both) "Delete $count" else "Delete ${chapterCount(count)}", onDelete, width, ShioriIcons.Trash)
    }
    val download = @Composable { width: Modifier ->
        val count = bulk.download.size
        PrimaryButton(if (both) "Download $count" else "Download ${chapterCount(count)}", { onDownload(bulk.download) }, width, ShioriIcons.Download)
    }
    when {
        both && !largeText() -> Row(modifier, Arrangement.spacedBy(10.dp)) {
            delete(Modifier.weight(1f))
            download(Modifier.weight(1f))
        }
        both -> Column(modifier, Arrangement.spacedBy(10.dp)) {
            download(Modifier.fillMaxWidth())
            delete(Modifier.fillMaxWidth())
        }
        bulk.delete.isNotEmpty() -> delete(modifier)
        else -> download(modifier)
    }
}
