package shiori.android.ui.shelf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiori.android.catalog.coverSource
import shiori.android.catalog.readingOrder
import shiori.android.catalog.toRef
import shiori.android.design.parts.Cover
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.Radius
import shiori.android.design.parts.RowNumber
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.nav.sharedCover
import shiori.android.ui.manga.chapterRows
import shiori.android.ui.manga.largeText
import shiori.android.ui.manga.numberWidth
import shiori.android.ui.manga.onDevice
import shiori.android.ui.manga.thisDevice
import shiori.app.library.SavedManga
import shiori.core.Chapter

/** The selected manga beside the shelf: its saved chapters, newest first. */
@Composable
internal fun ShelfDetail(
    saved: SavedManga,
    meta: String,
    /** The chapters the source lists; null when not known. Only for the counts: Read opens what is on the device. */
    listed: List<Chapter>?,
    onRead: (chapterId: String?) -> Unit,
    onOpen: () -> Unit,
) {
    val colors = Shiori.colors
    val list = rememberLazyListState()
    val rows = remember(saved.chapters) { chapterRows(readingOrder(emptyList(), saved.chapters.map { it.chapter }).asReversed()) }
    val numbers = numberWidth(remember(rows) { rows.map { it.number } })
    val order = remember(listed, saved.chapters) { readingOrder(listed.orEmpty(), saved.chapters.map { it.chapter }) }
    val missing = order.size - saved.chapters.size
    val more = if (missing > 0) "Get the other $missing" else "All chapters"
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.End))
            .padding(start = 8.dp, top = 12.dp, end = 12.dp, bottom = 12.dp)
            .surface(Radius.pane)
            .semantics { paneTitle = saved.manga.title },
    ) {
        LazyColumn(Modifier.fillMaxSize().fadingEdges(list).testTag("detail"), list, PaddingValues(bottom = 12.dp)) {
            item("header") {
                Row(Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
                    Cover(
                        saved.manga.coverSource(saved),
                        Modifier.sharedCover(saved.manga.toRef()).width(92.dp),
                        RoundedCornerShape(12.dp),
                    )
                    Column(Modifier.weight(1f).padding(top = 4.dp), Arrangement.spacedBy(5.dp)) {
                        Text(saved.manga.title, Modifier.semantics { heading() }, color = colors.text, style = ShioriType.screenTitle.copy(fontSize = 22.sp))
                        if (meta.isNotEmpty()) Text(meta, color = colors.textMuted, style = ShioriType.meta)
                        Text(onDevice(saved.chapters.size, listed?.let { saved.chapters.size + missing }), color = colors.accentText, style = ShioriType.meta.tabular())
                    }
                }
            }
            item("buttons") {
                val read = @Composable { modifier: Modifier -> PrimaryButton("Read", { onRead(rows.lastOrNull()?.id) }, modifier, ShioriIcons.Book) }
                val open = @Composable { modifier: Modifier -> SecondaryButton(more, onOpen, modifier) }
                val modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
                if (largeText()) {
                    Column(modifier, Arrangement.spacedBy(10.dp)) {
                        read(Modifier.fillMaxWidth())
                        open(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(modifier, Arrangement.spacedBy(10.dp)) {
                        read(Modifier.weight(1f))
                        open(Modifier.weight(1f))
                    }
                }
            }
            item("heading") {
                Text(
                    "Chapters",
                    Modifier.padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 6.dp).semantics { heading() },
                    color = colors.text,
                    style = ShioriType.paneTitle,
                )
            }
            items(rows, key = { it.id }, contentType = { "row" }) { row ->
                ListRow(
                    row.chapter.name,
                    Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
                    detail = row.scanlator,
                    minHeight = 48.dp,
                    titleLines = if (largeText()) 3 else 1,
                    onClick = { onRead(row.id) },
                    leading = { if (numbers > 0.dp) RowNumber(row.number, Modifier.width(numbers + 14.dp)) },
                    trailing = {
                        Box(Modifier.size(48.dp), Alignment.Center) {
                            Icon(ShioriIcons.Check, "On ${thisDevice()}", Modifier.size(17.dp), tint = colors.accentText)
                        }
                    },
                )
            }
        }
    }
}
