package shiori.android.ui.activity

import shiori.app.library.SavedManga
import shiori.android.ui.browse.besideRail
import shiori.android.shell.HeaderSettingsButton
import shiori.android.shell.HeaderIcon
import shiori.android.nav.WhenSectionLeft
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.clickable
import android.text.format.Formatter
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import shiori.android.catalog.coverSource
import shiori.android.catalog.isSame
import shiori.android.catalog.readingOrder
import shiori.android.catalog.toRef
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.motion.Motion
import shiori.android.design.parts.Cover
import shiori.android.design.parts.Divider
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.ProgressBar
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.SectionLabel
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.TextAction
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.di.AppContainer
import shiori.android.downloads.DownloadItem
import shiori.android.downloads.DownloadsFacade
import shiori.android.downloads.WaitReason
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.ui.browse.OPEN_BROWSER_CHECK
import shiori.android.ui.browse.rememberBrowserCheck
import shiori.android.ui.manga.thisDevice
import shiori.app.library.DownloadStatus
import shiori.app.library.LibraryState
import kotlin.math.roundToInt

/** What is being saved, what came of it, and what is on the device. */
@Composable
fun ActivityScreen(container: AppContainer, navigator: Navigator) {
    val downloads = container.downloads
    val items by downloads.items.collectAsStateWithLifecycle()
    val library by downloads.library.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    val secondScroll = rememberScrollState()
    WhenSectionLeft {
        scroll.scrollTo(0)
        secondScroll.scrollTo(0)
    }
    val read = { item: DownloadItem -> navigator.open(Route.Reader(item.manga.toRef(), item.firstChapter(library))) }
    val open = { saved: SavedManga -> navigator.open(Route.Manga(saved.manga.toRef())) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Downloads", Modifier.besideRail(), leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })
        when {
            items.isEmpty() && library.manga.isEmpty() -> EmptyState(
                ShioriIcons.Activity,
                "Nothing downloaded yet",
                "Chapters you download show up here while they are saved to ${thisDevice()}.",
            )
            LocalWindowLayout.current.twoPane -> TwoPane(
                first = {
                    Pane(scroll, inner = Modifier.padding(start = 4.dp, end = 16.dp)) {
                        if (items.isEmpty()) Idle()
                        ActiveSections(items, library, downloads, large = true)
                        EndedSections(items, library, downloads, read, large = true)
                    }
                },
                second = { Pane(secondScroll, inner = Modifier.padding(start = 16.dp, end = 20.dp)) { OnDevice(library, open, large = true) } },
                modifier = Modifier.weight(1f),
            )
            else -> Pane(scroll, Modifier.weight(1f), Modifier.padding(horizontal = 16.dp)) {
                ActiveSections(items, library, downloads, large = false)
                EndedSections(items, library, downloads, read, large = false)
                OnDevice(library, open, large = false)
            }
        }
    }
}

@Composable
private fun Idle() {
    Column {
        SectionLabel("Downloading", Modifier.heightIn(min = 48.dp))
        Box(Modifier.fillMaxWidth().surface(Radius.card).padding(20.dp)) {
            Text("Nothing is downloading.", color = Shiori.colors.textMuted, style = ShioriType.body)
        }
    }
}

private const val FEW = 8

/** The manga that take the most room, and how much that is. */
@Composable
private fun OnDevice(library: LibraryState, onOpen: (SavedManga) -> Unit, large: Boolean) {
    if (library.manga.isEmpty()) return
    val context = LocalContext.current
    var all by rememberSaveable { mutableStateOf(false) }
    val sorted = remember(library) { library.manga.sortedByDescending { it.sizeBytes } }
    val width = if (large) 52.dp else 44.dp
    Column {
        SectionLabel("On ${thisDevice()}, ${Formatter.formatShortFileSize(context, sorted.sumOf { it.sizeBytes })}", Modifier.heightIn(min = 48.dp))
        Column(Modifier.fillMaxWidth().surface(Radius.card).animateContentSize(Motion.spec(Motion.FADE_MS))) {
            (if (all) sorted else sorted.take(FEW)).forEachIndexed { index, saved ->
                key(saved.manga.sourceId, saved.manga.id, saved.manga.url) {
                    if (index > 0) Divider(Modifier.padding(horizontal = 12.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "open") { onOpen(saved) }.padding(horizontal = if (large) 14.dp else 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(saved.manga.coverSource(saved), Modifier.width(width), Radius.tile)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                            Text(saved.manga.title, color = Shiori.colors.text, style = ShioriType.row, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Detail(chapters(saved.chapters.size))
                        }
                        Detail(Formatter.formatShortFileSize(context, saved.sizeBytes))
                    }
                }
            }
            if (sorted.size > FEW) TextAction(if (all) "Show fewer" else "Show all ${sorted.size}", { all = !all }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Pane(scroll: ScrollState, modifier: Modifier = Modifier, inner: Modifier, content: @Composable () -> Unit) {
    Column(
        // The shadows of light cards need the room at the sides, so the pane pads inside its scroll.
        modifier.fillMaxSize().fadingEdges(scroll).verticalScroll(scroll).then(inner)
            .windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) { content() }
}

@Composable
private fun ActiveSections(items: List<DownloadItem>, library: LibraryState, downloads: DownloadsFacade, large: Boolean) {
    Section("Downloading", items.filter { it.status == DownloadStatus.RUNNING }) { item ->
        Entry(item, library, large, trailing = { CancelButton(item, downloads) }) {
            val percent = (item.progress * 100).roundToInt()
            val shown by animateFloatAsState(item.progress, Motion.spec(Motion.FADE_MS), label = "progress")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Detail(item.position(), Modifier.weight(1f))
                Detail("$percent%")
            }
            ProgressBar(shown)
        }
    }
    Section("Up next", items.filter { it.status == DownloadStatus.QUEUED }) { item ->
        Entry(item, library, large, trailing = { CancelButton(item, downloads) }) { Detail(item.waiting()) }
    }
}

@Composable
private fun EndedSections(
    items: List<DownloadItem>,
    library: LibraryState,
    downloads: DownloadsFacade,
    onRead: (DownloadItem) -> Unit,
    large: Boolean,
) {
    Section("Not finished", items.filter { it.status == DownloadStatus.FAILED }) { item ->
        Entry(
            item, library, large,
            trailing = { ShioriIconButton(ShioriIcons.Close, "Dismiss ${item.manga.title}", { downloads.dismiss(item.id) }, iconSize = 20.dp) },
        ) {
            Detail(item.error ?: "Something went wrong. Try again.")
            if (item.chaptersDone > 0) Detail("${item.chaptersDone} of ${chapters(item.chapterTotal)} on ${thisDevice()}")
            // Its text lines up with the lines above.
            val check = item.browserCheck
            val openCheck = rememberBrowserCheck { passed -> if (passed) downloads.retry(item.id) }
            TextAction(
                if (check == null) "Try again" else OPEN_BROWSER_CHECK,
                { if (check == null) downloads.retry(item.id) else openCheck(check) },
                Modifier.offset(x = (-12).dp),
            )
        }
    }
    val finished = items.filter { it.status == DownloadStatus.COMPLETE || it.status == DownloadStatus.CANCELLED }
    Section(
        "Finished", finished,
        // One by one: a failed download still waits for its retry.
        trailing = { TextAction("Clear finished", { finished.forEach { downloads.dismiss(it.id) } }) },
    ) { item ->
        val complete = item.status == DownloadStatus.COMPLETE
        Entry(
            item, library, large,
            trailing = {
                if (complete) PrimaryButton("Read", { onRead(item) }, Modifier.padding(end = 8.dp).semantics { contentDescription = "Read ${item.manga.title}" })
                else ShioriIconButton(ShioriIcons.Close, "Dismiss ${item.manga.title}", { downloads.dismiss(item.id) }, iconSize = 20.dp)
            },
        ) {
            Detail(
                when {
                    complete -> "${chapters(item.chapterTotal)} on ${thisDevice()}"
                    item.chaptersDone > 0 -> "Cancelled, ${chapters(item.chaptersDone)} on ${thisDevice()}"
                    else -> "Cancelled"
                },
            )
        }
    }
}

@Composable
private fun Section(
    title: String,
    items: List<DownloadItem>,
    trailing: @Composable () -> Unit = {},
    row: @Composable (DownloadItem) -> Unit,
) {
    if (items.isEmpty()) return
    Column {
        SectionLabel(title, Modifier.heightIn(min = 48.dp), trailing)
        Column(Modifier.fillMaxWidth().surface(Radius.card).animateContentSize(Motion.spec(Motion.FADE_MS))) {
            items.forEachIndexed { index, item ->
                key(item.id) {
                    if (index > 0) Divider(Modifier.padding(horizontal = 12.dp))
                    row(item)
                }
            }
        }
    }
}

@Composable
private fun Entry(
    item: DownloadItem,
    library: LibraryState,
    large: Boolean,
    trailing: @Composable () -> Unit,
    lines: @Composable () -> Unit,
) {
    val saved = remember(library, item.manga) { library.manga.firstOrNull { it.manga.isSame(item.manga) } }
    val width = if (large) 52.dp else 44.dp
    Row(
        Modifier.fillMaxWidth().padding(start = if (large) 14.dp else 12.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width, width * 7 / 5)) { Cover(item.manga.coverSource(saved), Modifier.width(width), Radius.tile) }
        Column(
            Modifier.weight(1f).semantics(mergeDescendants = item.status != DownloadStatus.FAILED) {},
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(item.manga.title, color = Shiori.colors.text, style = ShioriType.row, maxLines = 2, overflow = TextOverflow.Ellipsis)
            lines()
        }
        trailing()
    }
}

@Composable
private fun Detail(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = Shiori.colors.textMuted, style = ShioriType.meta.tabular())

@Composable
private fun CancelButton(item: DownloadItem, downloads: DownloadsFacade) =
    ShioriIconButton(ShioriIcons.Close, "Cancel ${item.manga.title}", { downloads.cancel(item.id) }, tint = Shiori.colors.textMuted, iconSize = 20.dp)

/** The first chapter it saved that is still there, in reading order; otherwise the first one on the device. */
internal fun DownloadItem.firstChapter(library: LibraryState): String? {
    val saved = library.manga.firstOrNull { it.manga.isSame(manga) }?.chapters.orEmpty().map { it.chapter }
    val order = readingOrder(emptyList(), saved)
    return (order.firstOrNull { it.id in savedChapterIds } ?: order.firstOrNull())?.id
}

internal fun DownloadItem.position(): String = "Chapter ${(chaptersDone + 1).coerceAtMost(chapterTotal)} of $chapterTotal"

internal fun DownloadItem.waiting(): String {
    val count = chapters(chapterTotal)
    return when (waitingFor) {
        WaitReason.WIFI -> "$count, waiting for Wi-Fi"
        WaitReason.NETWORK -> "$count, waiting for a connection"
        WaitReason.STORAGE -> "$count, waiting for free space"
        null -> "$count, waiting"
    }
}

private fun chapters(count: Int): String = if (count == 1) "1 chapter" else "$count chapters"
