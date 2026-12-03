package shiori.android.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import shiori.android.catalog.browserCheck
import shiori.android.catalog.forUser
import shiori.android.catalog.toRef
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.motion.RevealViewport
import shiori.android.design.motion.StaggeredReveal
import shiori.android.design.motion.rememberStaggeredReveal
import shiori.android.design.motion.revealItem
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.SearchField
import shiori.android.design.parts.SegmentedControl
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SkeletonRows
import shiori.android.design.parts.TextAction
import shiori.android.design.parts.fadingEdges
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.shell.HeaderIcon
import shiori.android.shell.HeaderSettingsButton
import shiori.app.library.SavedManga
import shiori.core.Manga
import kotlin.math.roundToInt

@Composable
fun BrowseScreen(container: AppContainer, navigator: Navigator) {
    val installed by container.sources.installedSources.collectAsStateWithLifecycle()
    val groups = remember(installed) { installed?.grouped() }
    when {
        groups == null -> Column(Modifier.fillMaxSize()) {
            BrowseHeader(navigator)
            SkeletonRows(4, Modifier.padding(horizontal = 16.dp))
        }
        groups.isEmpty() -> Column(Modifier.fillMaxSize()) {
            BrowseHeader(navigator)
            NoSourcesYet(container, navigator)
        }
        else -> SourceBrowser(container, navigator, groups)
    }
}

@Composable
private fun BrowseHeader(navigator: Navigator, padding: Dp = 0.dp) =
    ScreenHeader("Browse", Modifier.besideRail(padding), leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })

@Composable
private fun NoSourcesYet(container: AppContainer, navigator: Navigator) {
    var hasRepository by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(container, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            hasRepository = try {
                container.sources.listRepositories().isNotEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
    }
    val open = { navigator.open(Route.Repositories) }
    if (hasRepository) {
        EmptyState(
            ShioriIcons.Compass,
            "Install a source",
            "You have a repository. Pick a source from it, and its manga shows up here.",
            actionLabel = "Choose a source",
            onAction = open,
        )
    } else {
        EmptyState(
            ShioriIcons.Compass,
            "Add your first repository",
            "Shiori comes without manga. Small add-ons called sources bring it in, and a repository is a web address that " +
                "lists them. Paste the address of one you trust to begin.",
            actionLabel = "Add a repository",
            onAction = open,
        )
    }
}

@Composable
private fun SourceBrowser(container: AppContainer, navigator: Navigator, groups: List<SourceGroup>) {
    val model = viewModel { BrowseViewModel(container.sources, container.covers::awaitIdle) }
    val state by model.state.collectAsStateWithLifecycle()
    val library by container.downloads.library.collectAsStateWithLifecycle()
    val saved = remember(library) { library.manga.associateBy { it.manga.identity() } }

    var groupKey by rememberSaveable { mutableStateOf<String?>(null) }
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    var listing by rememberSaveable { mutableStateOf(Listing.POPULAR) }
    var query by rememberSaveable { mutableStateOf("") }
    val search = rememberTextFieldState()

    val everywhere = groupKey == ALL_SOURCES && groups.size > 1
    val allSources = viewModel { AllSourcesModel(container.sources) }
    val group = groups.firstOrNull { it.key == groupKey } ?: groups.first()
    val source = group.source(language)
    val request = BrowseRequest(source.id, if (source.supportsLatest) listing else Listing.POPULAR, query)
    LaunchedEffect(model, request, everywhere) { if (!everywhere) model.show(request) }
    LaunchedEffect(search) { snapshotFlow { search.text.isEmpty() }.collect { if (it) query = "" } }

    // Everything the layouts below share lives here, so folding from one to the other loses nothing.
    val chipScroll = rememberScrollState()
    val controlScroll = rememberScrollState()
    val languageMenu = rememberSaveable { mutableStateOf(false) }
    val generation = state.shown?.key.orEmpty()
    // A new list starts at its top, with a grid state of its own for the reveal to measure.
    val grid = rememberSaveable(generation, saver = LazyGridState.Saver) { LazyGridState() }
    val reveal = rememberStaggeredReveal(generation, ready = state.items.isNotEmpty())
    RevealViewport(reveal, grid)

    val layout = LocalWindowLayout.current
    val columns = layout.twoPane || layout.size.width >= 700.dp
    val separating = layout.hinge?.takeIf { it.isSeparating }
    // Little height left for results otherwise: the controls scroll away with them.
    val scrollsAway = layout.isShort || LocalDensity.current.fontScale > 1.3f

    val field = @Composable { modifier: Modifier ->
        SearchField(search, if (everywhere) "Search all sources" else "Search manga", modifier, busy = !everywhere && state.loading && state.items.isNotEmpty()) {
            query = search.text.toString().trim()
        }
    }
    val chips = @Composable { modifier: Modifier, edge: Dp ->
        SourceChips(
            groups, group.takeUnless { everywhere }, { groupKey = it.key }, { navigator.open(Route.Repositories) }, modifier, chipScroll, edge,
            onAll = { groupKey = ALL_SOURCES }.takeIf { groups.size > 1 },
        )
    }
    val showsOrder = !everywhere && query.isEmpty() && source.supportsLatest
    val showsLanguage = !everywhere && group.sources.size > 1
    val order = @Composable { modifier: Modifier ->
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            when {
                showsOrder -> SegmentedControl(
                    listOf(Listing.POPULAR to "Popular", Listing.LATEST to "Latest"),
                    listing,
                    { listing = it },
                    label = "Order",
                    modifier = Modifier.weight(1f),
                )
                query.isNotEmpty() -> Text("Results for “$query”", Modifier.weight(1f), color = Shiori.colors.textMuted, style = ShioriType.label)
            }
            if (showsLanguage) LanguageChoice(group, source.lang, languageMenu, { language = it })
        }
    }
    val hasOrderRow = showsOrder || showsLanguage || query.isNotEmpty() && !everywhere

    val controls = @Composable {
        Column(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (columns && (separating == null || separating.isVertical)) {
                FoldRow(
                    Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 20.dp, top = 8.dp),
                    left = { BrowseHeader(navigator, 4.dp) },
                    right = { field(Modifier) },
                )
                if (separating == null) {
                    Row(
                        Modifier.padding(start = 4.dp, end = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        chips(Modifier.weight(1f), 0.dp)
                        if (hasOrderRow) {
                            val room = (if (showsLanguage) 280 else 200) * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
                            order(Modifier.width(room.dp))
                        }
                    }
                } else {
                    FoldRow(Modifier.padding(start = 4.dp, end = 20.dp), left = { chips(Modifier, 0.dp) }, right = { order(Modifier) })
                }
            } else {
                Column {
                    BrowseHeader(navigator)
                    field(Modifier.padding(horizontal = 16.dp))
                }
                chips(Modifier, 16.dp)
                if (hasOrderRow) order(Modifier.padding(horizontal = 16.dp))
            }
        }
    }

    val results = @Composable { header: (@Composable () -> Unit)? ->
        if (everywhere) AllSources(
            query, groups, language, allSources, header,
            edge = PaddingValues(start = if (columns) 4.dp else 16.dp, end = if (columns) 20.dp else 16.dp),
            onOpen = { navigator.open(Route.Manga(it.toRef())) },
            onPick = { groupKey = it.key },
        ) else Results(
            state = state,
            sourceName = group.name,
            columns = columns && (separating == null || separating.isVertical),
            header = header,
            grid = grid,
            reveal = reveal,
            model = model,
            saved = saved,
            onOpen = { navigator.open(Route.Manga(it.toRef())) },
            onExtensions = { navigator.open(Route.Repositories) },
        )
    }
    when {
        separating != null && !separating.isVertical -> TwoPane(
            first = { Column(Modifier.verticalScroll(controlScroll)) { controls() } },
            second = { results(null) },
        )
        // The header scrolls too, so the status bar needs its room all the time.
        scrollsAway -> Box(Modifier.windowInsetsPadding(WindowInsets.statusBars)) { results(controls) }
        else -> Column(Modifier.fillMaxSize()) {
            controls()
            Box(Modifier.weight(1f)) { results(null) }
        }
    }
}

@Composable
private fun Results(
    state: BrowseState,
    sourceName: String,
    columns: Boolean,
    header: (@Composable () -> Unit)?,
    grid: LazyGridState,
    reveal: StaggeredReveal,
    model: BrowseViewModel,
    saved: Map<Any, SavedManga>,
    onOpen: (Manga) -> Unit,
    onExtensions: () -> Unit,
) {
    val nearEnd by remember(grid) {
        derivedStateOf {
            val info = grid.layoutInfo
            info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd, state.nextPage, state.shown) {
        if (nearEnd && state.nextPage != null && state.moreError == null) model.loadMore()
    }

    val message: (@Composable () -> Unit)? = when {
        state.error != null -> {
            { SourceProblemState(state.error.asProblem(sourceName), state.failedAt, model::retry, onExtensions) }
        }
        state.items.isEmpty() && state.loading || state.shown == null -> {
            { SkeletonRows(6, Modifier.padding(horizontal = 4.dp)) }
        }
        state.items.isEmpty() -> {
            {
                val query = state.shown.query
                EmptyState(
                    ShioriIcons.Search,
                    "Nothing found",
                    if (query.isEmpty()) "$sourceName lists nothing here." else "$sourceName has nothing for “$query”. Check the spelling or try another source.",
                )
            }
        }
        else -> null
    }
    val direction = LocalLayoutDirection.current
    val edges = PaddingValues(
        start = if (columns) 4.dp else 16.dp,
        end = if (columns) 20.dp else 16.dp,
        bottom = 20.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    )
    val padding = with(LocalDensity.current) { edges.calculateStartPadding(direction).roundToPx() }
    var left by remember { mutableIntStateOf(0) }
    val cells = if (columns) FoldedCells(left + padding, foldX(), direction == LayoutDirection.Rtl) else GridCells.Fixed(1)

    if (message != null && header == null) {
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) { message() }
        return
    }
    LazyVerticalGrid(
        columns = cells,
        modifier = Modifier.fillMaxSize().onPlaced { left = it.positionInWindow().x.roundToInt() }.fadingEdges(grid).testTag("results"),
        state = grid,
        contentPadding = edges,
        horizontalArrangement = Arrangement.spacedBy(ColumnGap),
        verticalArrangement = Arrangement.spacedBy(if (columns) 14.dp else 10.dp),
    ) {
        // Not a string key: only results take part in the reveal.
        if (header != null) item(key = 0, span = { GridItemSpan(maxLineSpan) }) { FullBleed(edges) { header() } }
        if (message != null) {
            item(key = 1, span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.heightIn(min = 120.dp, max = 420.dp)) { message() } }
        } else {
            items(state.items, key = { it.id }, contentType = { "manga" }) { manga ->
                ResultCard(
                    manga = manga,
                    saved = saved[manga.identity()],
                    count = when {
                        manga.id !in model.counts -> if (model.countsPaused) CountLine.None else CountLine.Loading
                        else -> model.counts[manga.id]?.let { CountLine.Known(it) } ?: CountLine.None
                    },
                    onClick = { onOpen(manga) },
                    loadCount = { model.loadCount(manga) },
                    modifier = Modifier.revealItem(reveal, manga.id),
                    large = columns,
                )
            }
            if (state.loadingMore || state.moreError != null) {
                item(key = 2, span = { GridItemSpan(maxLineSpan) }) { MoreRow(state.moreError, model::loadMore) }
            }
        }
    }
}

/** Undoes the grid's side padding for the controls, which have their own. */
@Composable
private fun FullBleed(edges: PaddingValues, content: @Composable () -> Unit) {
    val direction = LocalLayoutDirection.current
    Layout(content) { measurables, constraints ->
        val start = edges.calculateStartPadding(direction).roundToPx()
        val extra = start + edges.calculateRightPaddingPx(this, direction)
        val child = measurables.single().measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra))
        layout(constraints.maxWidth, child.height) { child.placeRelative(-start, 0) }
    }
}

private fun PaddingValues.calculateRightPaddingPx(density: Density, direction: LayoutDirection): Int =
    with(density) { (if (direction == LayoutDirection.Ltr) calculateRightPadding(direction) else calculateLeftPadding(direction)).roundToPx() }

@Composable
private fun MoreRow(error: Throwable?, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (error == null) {
            CircularProgressIndicator(
                Modifier.size(22.dp).semantics { contentDescription = "Loading more" },
                color = Shiori.colors.accentText,
                strokeWidth = 2.dp,
            )
        } else {
            Text(error.forUser(), Modifier.weight(1f, fill = false), color = Shiori.colors.textMuted, style = ShioriType.meta)
            val openCheck = rememberBrowserCheck { passed -> if (passed) onRetry() }
            val check = error.browserCheck()
            if (check == null) TextAction("Try again", onRetry) else TextAction(OPEN_BROWSER_CHECK, { openCheck(check) })
        }
    }
}

/** In place of a group's key: one search through all of them. */
private const val ALL_SOURCES = "all"

private fun Manga.identity(): Any = Triple(sourceId, id, url)
