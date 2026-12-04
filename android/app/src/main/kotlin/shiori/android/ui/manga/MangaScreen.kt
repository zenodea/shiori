package shiori.android.ui.manga

import shiori.android.ui.shelf.FinishButton
import shiori.android.catalog.toRef
import shiori.android.design.parts.SecondaryButton
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import shiori.android.backcover.privateKey
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import shiori.android.catalog.MangaRef
import shiori.android.catalog.coverSource
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.motion.rememberStaggeredReveal
import shiori.android.design.parts.Cover
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.sharedCover
import shiori.android.reader.ChapterState
import shiori.android.ui.browse.rememberBrowserCheck

/** px: scrolled further, the cover is not where it was. */
private const val SCROLLED_AWAY = 60

private enum class Asking { REMOVE_ALL, DELETE_SELECTED, LEAVE_LIBRARY }

/** One manga: what it is, and its chapters. */
@Composable
fun MangaScreen(container: AppContainer, navigator: Navigator, manga: MangaRef) {
    val model = viewModel { MangaViewModel(manga, container) }
    val ui by model.ui.collectAsStateWithLifecycle()
    val twoPane = LocalWindowLayout.current.twoPane
    val list = rememberLazyListState()
    val place = rememberSaveable(saver = ChapterPlace.saver(list)) { ChapterPlace(list) }
    val selection = rememberSaveable(saver = ChapterSelection.Saver) { ChapterSelection() }
    var asking by rememberSaveable { mutableStateOf<Asking?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val reveal = rememberStaggeredReveal("chapters", ready = ui.rows != null)
    val openCheck = rememberBrowserCheck { passed -> if (passed) model.refresh() }
    val kept by container.shelf.state.collectAsStateWithLifecycle()
    val stored = remember(kept, manga) { kept?.get(manga) }
    val reading by rememberUpdatedState(stored?.place)
    val onDevice = ui.saved != null || ui.activeCount > 0
    val inLibrary = stored?.inLibrary == true || onDevice
    val total = ui.rows?.size?.takeUnless { ui.onlySaved }
    LaunchedEffect(total, stored?.inLibrary) { if (total != null && stored?.inLibrary == true) container.shelf.counted(manga, total) }
    val listed = ui.loaded.listed
    LaunchedEffect(listed, stored?.inLibrary) {
        if (listed != null && stored?.inLibrary == true) container.updates.listed(manga, listed, seen = true)
        container.updates.seen(manga)
    }
    val actions = remember(model, navigator, openCheck) {
        ChapterActions(
            read = { id -> navigator.open(Route.Reader(manga, id, reading?.takeIf { it.chapterId == id && !it.finished }?.page ?: 0)) },
            download = { model.download(listOf(it)) },
            cancel = { model.cancel(listOf(it)) },
            refresh = model::refresh,
            openCheck = openCheck,
        )
    }
    BackHandler(selection.active) { selection.stop() }
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // Only with covers on the back is there anything to hide.
    val haptics = LocalHapticFeedback.current
    val privacy = @Composable {
        if (inLibrary) FinishButton(stored?.done == true) { done ->
            haptics.performHapticFeedback(if (done) HapticFeedbackType.Confirm else HapticFeedbackType.ToggleOff)
            container.shelf.done(ui.manga.toRef(), done)
        }
        if (settings?.coverOnBack == true) {
            val key = remember(manga) { manga.privateKey() }
            val hidden = settings?.privateCovers?.contains(key) == true
            ShioriIconButton(
                if (hidden) ShioriIcons.EyeOff else ShioriIcons.Eye,
                if (hidden) "Show this cover on the back" else "Keep this cover off the back",
                { scope.launch { container.settings.update { it.copy(privateCovers = if (hidden) it.privateCovers - key else it.privateCovers + key) } } },
                tint = if (hidden) Shiori.colors.accentText else Shiori.colors.textMuted,
                iconSize = 20.dp,
            )
        }
    }

    val bulk = @Composable {
        BulkBar(
            ui, selection,
            onDownload = {
                model.download(it)
                selection.stop()
            },
            onCancel = { chapters ->
                model.cancel(chapters.map { it.id })
                selection.stop()
            },
            onDelete = { asking = Asking.DELETE_SELECTED },
        )
    }
    val description = @Composable {
        val text = ui.manga.description
        if (!text.isNullOrBlank()) Description(text, expanded, { expanded = !expanded })
    }
    val read = @Composable { modifier: Modifier ->
        val from = remember(reading, ui.rows, ui.onlySaved) { reading?.resume(ui.rows?.asReversed()?.map { it.chapter }, complete = ui.rows != null && !ui.onlySaved) }
        ReadAndKeep(
            if (from == null) "Read" else "Continue", enabled = !ui.nothingToRead, inLibrary, modifier,
            onRead = { navigator.open(if (from == null) Route.Reader(manga, ui.first) else Route.Reader(manga, from.chapterId, from.page)) },
            onKeep = {
                when {
                    !inLibrary -> container.shelf.add(ui.manga.toRef())
                    onDevice -> asking = Asking.LEAVE_LIBRARY
                    else -> container.shelf.remove(manga)
                }
            },
        )
    }

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        if (twoPane) {
            TwoPane(
                first = {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).padding(start = 12.dp, end = 32.dp, bottom = 16.dp)) {
                        TopBar(null, ui.saved != null, navigator::back, privacy) { asking = Asking.REMOVE_ALL }
                        Details(manga, ui, description, Modifier.weight(1f).padding(start = 20.dp))
                        read(Modifier.padding(start = 20.dp, top = 12.dp))
                    }
                },
                second = {
                    Column(
                        Modifier
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                            .padding(start = 8.dp, top = 12.dp, end = 12.dp, bottom = 12.dp)
                            .surface(Radius.pane),
                    ) {
                        ChapterList(ui, list, place, reveal, selection, actions, rowHeight = 50.dp, Modifier.weight(1f), reading = reading)
                        bulk()
                    }
                },
            )
        } else {
            val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
            Column(Modifier.fillMaxSize()) {
                TopBar(ui.manga.title.takeIf { scrolled }, ui.saved != null, navigator::back, privacy) { asking = Asking.REMOVE_ALL }
                ChapterList(
                    ui, list, place, reveal, selection, actions, rowHeight = 52.dp, Modifier.weight(1f), reading = reading,
                    hero = {
                        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            SideBySide(manga, ui) { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < SCROLLED_AWAY }
                            read(Modifier)
                            description()
                        }
                    },
                )
                Box(Modifier.background(Shiori.colors.surface).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))) {
                    bulk()
                    Spacer(Modifier.fillMaxWidth())
                }
            }
        }
    }

    val device = thisDevice()
    val selectedSaved = ui.chaptersThat(selection.ids) { it == ChapterState.Saved }
    when (asking) {
        null -> Unit
        Asking.REMOVE_ALL -> ConfirmDialog(
            title = "Remove from $device?",
            message = "This deletes ${chapterCount(ui.saved?.chapters.orEmpty().size)} of ${ui.manga.title} and stops its downloads.",
            confirm = "Remove",
            onConfirm = {
                asking = null
                selection.stop()
                model.removeAll()
            },
            onDismiss = { asking = null },
        )
        Asking.LEAVE_LIBRARY -> ConfirmDialog(
            title = "Remove from your library?",
            message = "This also deletes ${chapterCount(ui.saved?.chapters.orEmpty().size)} of ${ui.manga.title} from $device and stops its downloads.",
            confirm = "Remove",
            onConfirm = {
                asking = null
                selection.stop()
                model.leaveLibrary()
            },
            onDismiss = { asking = null },
        )
        Asking.DELETE_SELECTED -> ConfirmDialog(
            title = "Delete ${chapterCount(selectedSaved.size)}?",
            message = "They are removed from $device. You can download them again while the source has them.",
            confirm = "Delete",
            onConfirm = {
                asking = null
                model.remove(selectedSaved.map { it.id })
                selection.stop()
            },
            onDismiss = { asking = null },
        )
    }
}

/** Side by side while the words fit, otherwise one below the other. */
@Composable
private fun ReadAndKeep(label: String, enabled: Boolean, inLibrary: Boolean, modifier: Modifier, onRead: () -> Unit, onKeep: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val read = @Composable { width: Modifier -> PrimaryButton(label, onRead, width, ShioriIcons.Book, enabled) }
    val keep = @Composable { width: Modifier ->
        SecondaryButton(
            if (inLibrary) "In library" else "Add to library",
            {
                haptics.performHapticFeedback(if (inLibrary) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                onKeep()
            },
            width, if (inLibrary) ShioriIcons.Check else ShioriIcons.Plus,
        )
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (largeText() || maxWidth < 340.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                read(Modifier.fillMaxWidth())
                keep(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                read(Modifier.weight(1f))
                keep(Modifier.weight(1.2f))
            }
        }
    }
}

@Composable
private fun TopBar(title: String?, canRemove: Boolean, onBack: () -> Unit, privacy: @Composable () -> Unit, onRemove: () -> Unit) {
    val colors = Shiori.colors
    val alpha by animateFloatAsState(if (title == null) 0f else 1f, Motion.spec(Motion.FADE_MS), label = "title")
    val last = remember { mutableStateOf("") }.apply { if (title != null) value = title }
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShioriIconButton(ShioriIcons.Back, "Back", onBack, tint = colors.text, iconSize = 24.dp)
        Text(
            last.value,
            Modifier.weight(1f).alpha(alpha).padding(horizontal = 8.dp).clearAndSetSemantics {},
            color = colors.text,
            style = ShioriType.paneTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        privacy()
        AnimatedVisibility(canRemove, enter = fadeIn(Motion.spec(Motion.FADE_MS)), exit = fadeOut(Motion.spec(Motion.FADE_MS))) {
            ShioriIconButton(ShioriIcons.Trash, "Remove from ${thisDevice()}", onRemove, tint = colors.textMuted, iconSize = 20.dp)
        }
    }
}

/** The left pane: a large cover above the text, or beside it when the pane is low. */
@Composable
private fun Details(manga: MangaRef, ui: MangaUi, description: @Composable () -> Unit, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val low = maxHeight < 480.dp
        val coverWidth: Dp = (maxHeight * 0.62f * 5f / 7f).coerceIn(140.dp, 250.dp)
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().fadingEdges(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (low) {
                SideBySide(manga, ui) { scroll.value < SCROLLED_AWAY }
            } else {
                Cover(ui.manga.coverSource(ui.saved), Modifier.sharedCover(manga, destination = true) { scroll.value < SCROLLED_AWAY }.width(coverWidth), RoundedCornerShape(18.dp))
                Titles(ui, ShioriType.mangaTitleLarge, ShioriType.body)
            }
            description()
        }
    }
}

@Composable
private fun SideBySide(manga: MangaRef, ui: MangaUi, visible: () -> Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Cover(ui.manga.coverSource(ui.saved), Modifier.sharedCover(manga, destination = true, visible).width(104.dp))
        Titles(ui, ShioriType.screenTitle, ShioriType.meta, Modifier.weight(1f).padding(top = 4.dp))
    }
}

@Composable
private fun Titles(ui: MangaUi, title: TextStyle, detail: TextStyle, modifier: Modifier = Modifier) {
    val colors = Shiori.colors
    val reduced = LocalReducedMotion.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(ui.manga.title, Modifier.semantics { heading() }, color = colors.text, style = title)
        if (ui.meta.isNotEmpty()) Text(ui.meta, color = colors.textMuted, style = detail)
        val total = ui.rows?.size?.takeUnless { ui.onlySaved }
        val count = if (ui.rows == null && ui.saved == null) "" else onDevice(ui.savedCount, total)
        val waiting = ui.states.waitingFor?.text()
        AnimatedContent(listOfNotNull(count.ifEmpty { null }, waiting).joinToString(" · "), transitionSpec = { stateChange(reduced) }, label = "count") {
            Text(it, color = colors.accentText, style = detail.tabular())
        }
    }
}
