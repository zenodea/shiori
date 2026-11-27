package shiori.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import shiori.app.MacWindowAppearance
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import java.math.BigDecimal
import shiori.app.fake.FakeWorkbenchStateHolder
import shiori.core.Chapter
import shiori.core.ExportPlan
import shiori.core.ExportRoute
import shiori.core.KindleModel
import shiori.core.KindlePresets
import shiori.core.Manga
import shiori.core.Source
import shiori.engine.EngineState

@Composable
fun WorkbenchScreen(
    state: WorkbenchUiState,
    onEvent: (WorkbenchEvent) -> Unit,
    kindlePickerInitiallyExpanded: Boolean = false,
    sourceLanguagePickerInitiallyExpanded: Boolean = false,
    /** Offscreen screenshots render the settled layout, without the staggered reveal. */
    forceReducedMotion: Boolean = false,
) {
    val dark = when (state.themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    ShioriTheme(darkTheme = dark) {
        val reducedMotion = forceReducedMotion || rememberReducedMotion()
        val sourceKeys = remember(state.sources, state.engineState, state.isFakeMode) {
            if (state.isFakeMode || state.engineState is EngineState.Ready) visibleSourceGroups(state.sources).map { "${it.name}-${it.languages.first().id}" } else emptyList()
        }
        val browseKeys = remember(state.mangaResults) { state.mangaResults.map(Manga::id) }
        val chapterKeys = remember(state.chapters, state.sortAscending) {
            (if (state.sortAscending) state.chapters.sortedBy(Chapter::number) else state.chapters.sortedByDescending(Chapter::number)).map(Chapter::id)
        }
        val reveals = WorkbenchReveals(
            rememberRevealBatch("startup", sourceKeys, reducedMotion),
            rememberRevealBatch(state.browseRevision, browseKeys, reducedMotion),
            rememberRevealBatch(state.chapterRevision, chapterKeys, reducedMotion),
            reducedMotion,
        )
        CompositionLocalProvider(LocalWorkbenchReveals provides reveals) {
        PollKindleDeviceWhileFocused { onEvent(WorkbenchEvent.RefreshKindleDevice) }
        val palette = LocalShioriPalette.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg)
                .drawBehind {
                    drawRect(Brush.radialGradient(
                        colors = listOf(if (palette.isDark) Color(0xFFB4436A).copy(alpha = 0.16f) else Color(0xFFFFCAD4).copy(alpha = 0.5f), Color.Transparent),
                        center = Offset.Zero,
                        radius = size.width * 0.75f,
                    ))
                }
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        ) {
            TopBar(state, onEvent)
            if (state.section == AppSection.DOWNLOADS) {
                DownloadsSection(state, onEvent, Modifier.weight(1f).fillMaxWidth())
            } else BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (maxWidth >= 1100.dp) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SourcesPane(state, onEvent, Modifier.width(232.dp).fillMaxHeight(), sourceLanguagePickerInitiallyExpanded)
                        MainPane(state, onEvent, Modifier.weight(1f).fillMaxHeight().widthIn(min = 520.dp))
                        ExportPane(
                            state,
                            onEvent,
                            Modifier.width(320.dp).fillMaxHeight(),
                            kindlePickerInitiallyExpanded,
                        )
                    }
                } else {
                    val workbenchScrollState = rememberScrollState()
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(workbenchScrollState),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SourcesPane(state, onEvent, Modifier.fillMaxWidth().height(300.dp), sourceLanguagePickerInitiallyExpanded)
                            MainPane(state, onEvent, Modifier.fillMaxWidth().height(560.dp))
                            ExportPane(
                                state,
                                onEvent,
                                Modifier.fillMaxWidth().height(600.dp),
                                kindlePickerInitiallyExpanded,
                            )
                        }
                        VerticalOverflowFades(workbenchScrollState.canScrollBackward, workbenchScrollState.canScrollForward, palette.bg, Modifier.fillMaxSize())
                    }
                }
            }
        }
        WorkbenchDialogs(state, onEvent)
        }
    }
}

/** The app's AWT window, so the top bar can drag it. Null in previews and screenshots. */
val LocalAppWindow = staticCompositionLocalOf<java.awt.Window?> { null }

/** True in fullscreen, macOS native fullscreen included: the window fills its screen and has no window buttons. */
private fun java.awt.Window.isFullscreen(): Boolean =
    (this as? androidx.compose.ui.awt.ComposeWindow)?.placement == androidx.compose.ui.window.WindowPlacement.Fullscreen ||
        graphicsConfiguration?.bounds == bounds

/** Follows [isFullscreen] as the window is resized or moved. */
@Composable
private fun rememberWindowFullscreen(window: java.awt.Window?): Boolean {
    var fullscreen by remember(window) { mutableStateOf(window?.isFullscreen() == true) }
    androidx.compose.runtime.DisposableEffect(window) {
        val listener = object : java.awt.event.ComponentAdapter() {
            override fun componentResized(event: java.awt.event.ComponentEvent) { fullscreen = window?.isFullscreen() == true }
            override fun componentMoved(event: java.awt.event.ComponentEvent) { fullscreen = window?.isFullscreen() == true }
        }
        window?.addComponentListener(listener)
        onDispose { window?.removeComponentListener(listener) }
    }
    return fullscreen
}

/**
 * Drags [window] from the element's empty areas; children that consume the press stay clickable.
 * A maximized or fullscreen window stays where it is.
 */
private fun Modifier.windowDrag(window: java.awt.Window?): Modifier =
    if (window == null) this else pointerInput(window) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            val startPointer = java.awt.MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
            val startWindow = window.location
            val maximized = window.isFullscreen() ||
                (window as? java.awt.Frame)?.let { it.extendedState and java.awt.Frame.MAXIMIZED_BOTH != 0 } == true
            drag(down.id) { change ->
                change.consume()
                val pointer = java.awt.MouseInfo.getPointerInfo()?.location
                if (pointer != null && !maximized) {
                    window.setLocation(startWindow.x + pointer.x - startPointer.x, startWindow.y + pointer.y - startPointer.y)
                }
            }
        }
    }

@Composable
private fun TopBar(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val window = LocalAppWindow.current
    val fullscreen = rememberWindowFullscreen(window)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .windowDrag(window)
            // The native window buttons sit over the bar's left end on macOS, except in fullscreen, where they are hidden.
            .padding(start = if (MacWindowAppearance.windowButtonsInsetDp > 0 && !fullscreen) (MacWindowAppearance.windowButtonsInsetDp - 12).dp else 4.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        androidx.compose.foundation.Image(
            painter = rememberShioriIconPainter(),
            contentDescription = "Shiori app icon",
            modifier = Modifier.size(24.dp),
        )
        WText("Shiori", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = palette.text)
        SectionSwitch(state.section, { onEvent(WorkbenchEvent.SetSection(it)) }, Modifier.padding(start = 12.dp))
        // The pill is centred in the free space; the space around it stays empty so it drags the window.
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            SearchPill(
                query = state.searchQuery,
                isLoading = state.isLoading && !state.isLoadingSource && state.loadingMangaId == null,
                onQueryChange = { onEvent(WorkbenchEvent.SearchChanged(it)) },
                onSubmit = { onEvent(WorkbenchEvent.SubmitSearch) },
                modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(),
            )
        }
        ExportsControl(state, onEvent)
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) { onEvent(WorkbenchEvent.OpenSettings) }
                .semantics { contentDescription = "Settings" },
            contentAlignment = Alignment.Center,
        ) {
            ShioriIcon(ShioriIcons.Sliders, size = 18.dp, tint = palette.text2)
        }
    }
}

/** "Browse | Downloaded": one rose thumb slides under the selected section. */
@Composable
private fun SectionSwitch(
    section: AppSection,
    onSelect: (AppSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalShioriPalette.current
    val density = LocalDensity.current
    val reducedMotion = LocalWorkbenchReveals.current.reducedMotion
    val trackShape = RoundedCornerShape(12.dp)
    val sections = AppSection.entries
    // Options hug their labels, so the thumb follows each option's measured position and width.
    val bounds = remember { mutableStateMapOf<AppSection, Pair<Int, Int>>() }
    val selectedBounds = bounds[section]
    // The thumb snaps to its first measured place, then slides on later changes.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(selectedBounds != null) {
        if (selectedBounds != null) {
            withFrameNanos { }
            settled = true
        }
    }
    val motion = tween<androidx.compose.ui.unit.Dp>(durationMillis = if (reducedMotion || !settled) 0 else 200)
    val thumbOffset by animateDpAsState(with(density) { (selectedBounds?.first ?: 0).toDp() }, motion, label = "section-thumb-offset")
    val thumbWidth by animateDpAsState(with(density) { (selectedBounds?.second ?: 0).toDp() }, motion, label = "section-thumb-width")
    Box(
        modifier
            .controlShadow(palette, trackShape)
            .height(36.dp)
            .clip(trackShape)
            .background(palette.surface)
            .border(1.dp, palette.surfaceBorder, trackShape)
            .padding(3.dp),
    ) {
        if (selectedBounds != null) {
            Box(Modifier.offset(x = thumbOffset).width(thumbWidth).fillMaxHeight().clip(RoundedCornerShape(9.dp)).background(palette.accent))
        }
        Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            sections.forEach { option ->
                val selected = option == section
                val labelColor by animateColorAsState(
                    if (selected) palette.onAccent else palette.textMuted,
                    tween(durationMillis = if (reducedMotion) 0 else 200),
                    label = "section-label-color",
                )
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .onGloballyPositioned { bounds[option] = it.positionInParent().x.toInt() to it.size.width }
                        .clip(RoundedCornerShape(9.dp))
                        .clickable(role = Role.Tab) { onSelect(option) }
                        .semantics { this.selected = selected }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WText(if (option == AppSection.BROWSE) "Browse" else "Downloaded", style = MaterialTheme.typography.labelLarge, color = labelColor, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun SearchPill(
    query: String,
    isLoading: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalShioriPalette.current
    var focused by remember { mutableStateOf(false) }
    val searchShape = RoundedCornerShape(999.dp)
    val searchShadow = palette.accent.copy(alpha = if (palette.isDark) 0.2f else 0.1f)
    Row(
        modifier = modifier
            .shadow(if (palette.isDark) 5.dp else 3.dp, searchShape, ambientColor = searchShadow, spotColor = searchShadow)
            .height(36.dp)
            .clip(searchShape)
            .background(palette.surface)
            .border(1.dp, palette.surfaceBorder, searchShape)
            .padding(start = 14.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(Modifier.size(18.dp)) {
            val unit = size.width / 18f
            drawCircle(palette.textMuted, radius = 5.5f * unit, center = Offset(7.5f, 7.5f) * unit, style = Stroke(1.7f * unit))
            drawLine(palette.textMuted, Offset(11.5f, 11.5f) * unit, Offset(16f, 16f) * unit, strokeWidth = 1.7f * unit, cap = StrokeCap.Round)
        }
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false
                    else when (event.key) {
                        Key.Enter -> { onSubmit(); true }
                        Key.Escape -> { onQueryChange(""); true }
                        else -> false
                    }
                },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.text),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty() && !focused) WText("Search manga", color = palette.textMuted, style = MaterialTheme.typography.bodyMedium)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Box(Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button) { onQueryChange("") }
                .semantics { contentDescription = "Clear search" }, contentAlignment = Alignment.Center) {
                WText("×", color = palette.textMuted, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = palette.accent,
                trackColor = palette.divider,
                strokeWidth = 2.dp,
            )
        }
    }
}

private data class SourceGroup(val name: String, val languages: List<Source>) {
    val defaultSource: Source
        get() = languages.firstOrNull { it.lang.equals("en", ignoreCase = true) } ?: languages.first()
}

private fun Source.isLocalSource(): Boolean {
    val normalizedName = name.trim().lowercase()
    return normalizedName == "local" || normalizedName == "local source" ||
        extensionPackageName?.endsWith(".source.local", ignoreCase = true) == true
}

private fun visibleSourceGroups(sources: List<Source>): List<SourceGroup> = sources
    .asSequence()
    .filterNot(Source::isLocalSource)
    .groupBy { source -> "${source.extensionPackageName.orEmpty().lowercase()}|${source.name.trim().lowercase()}" }
    .values
    .map { variants ->
        val ordered = variants.sortedWith(
            compareBy<Source>({ if (it.lang.equals("en", ignoreCase = true)) 0 else 1 }, { it.lang.lowercase() }),
        )
        SourceGroup(ordered.first().name, ordered)
    }

@Composable
private fun SourcesPane(
    state: WorkbenchUiState,
    onEvent: (WorkbenchEvent) -> Unit,
    modifier: Modifier = Modifier,
    languagePickerInitiallyExpanded: Boolean = false,
) {
    val palette = LocalShioriPalette.current
    val sourceGroups = remember(state.sources) { visibleSourceGroups(state.sources) }
    val reveals = LocalWorkbenchReveals.current
    PaneCard(modifier) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                WText("Sources", style = MaterialTheme.typography.labelLarge, color = palette.text)
                WText(sourceGroups.size.toString(), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
            }
            val engineReady = state.isFakeMode || state.engineState is EngineState.Ready
            when {
                !engineReady -> EngineStartupContent(state, onEvent, Modifier.weight(1f).fillMaxWidth())
                sourceGroups.isEmpty() -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    EmptyHint("No sources yet", "Install a source extension to start browsing.")
                }
                else -> {
                    val sourceScrollState = rememberLazyListState()
                    CaptureRevealViewport(reveals.sources, sourceScrollState)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = sourceScrollState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(sourceGroups, key = { _, group -> "${group.name}-${group.languages.first().id}" }) { index, group ->
                                val selectedSource = group.languages.firstOrNull { it.id == state.selectedSourceId } ?: group.defaultSource
                                Box(Modifier.fillMaxWidth().revealItem(reveals.sources, "${group.name}-${group.languages.first().id}", reveals.reducedMotion)) {
                                SourceRow(
                                    group = group,
                                    activeSource = selectedSource,
                                    index = index,
                                    selected = group.languages.any { it.id == state.selectedSourceId },
                                    iconBytes = selectedSource.iconUrl?.let(state.remoteImages::get),
                                    onLoadIcon = { url, width, height -> onEvent(WorkbenchEvent.LoadRemoteImage(url, width, height, sourceIcon = true)) },
                                    onReleaseIcon = { onEvent(WorkbenchEvent.ReleaseRemoteImage(it)) },
                                    onClick = { onEvent(WorkbenchEvent.SelectSource(selectedSource.id)) },
                                    onSelectLanguage = { sourceId -> onEvent(WorkbenchEvent.SelectSource(sourceId)) },
                                    languagePickerInitiallyExpanded = languagePickerInitiallyExpanded && group.languages.any { it.id == state.selectedSourceId },
                                )
                                }
                            }
                        }
                        VerticalOverflowFades(sourceScrollState.canScrollBackward, sourceScrollState.canScrollForward, palette.surface, Modifier.fillMaxSize())
                    }
                }
            }
            SecondaryButton(
                text = "+   Add repository",
                onClick = { onEvent(WorkbenchEvent.OpenRepositoryManager) },
                modifier = Modifier.fillMaxWidth(),
                enabled = engineReady,
                height = 44.dp,
            )
        }
    }
}

@Composable
private fun EngineStartupContent(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    Column(
        modifier = modifier.padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when (val engineState = state.engineState) {
            EngineState.Stopped, EngineState.Starting -> {
                CircularProgressIndicator(color = palette.accent, trackColor = palette.divider, strokeWidth = 2.dp)
                WText("Starting Suwayomi…", modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
            }
            is EngineState.Downloading -> {
                CircularProgressIndicator(color = palette.accent, trackColor = palette.divider, strokeWidth = 2.dp)
                val percent = engineState.progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
                WText("Downloading Suwayomi$percent", modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
            }
            is EngineState.Failed -> {
                EmptyHint("Source engine failed", state.engineStateMessage ?: "Could not start Suwayomi.")
                PrimaryButton("Retry", { onEvent(WorkbenchEvent.Retry) }, height = 44.dp)
            }
            is EngineState.Ready -> Unit
        }
    }
}

@Composable
private fun SourceRow(
    group: SourceGroup,
    activeSource: Source,
    index: Int,
    selected: Boolean,
    iconBytes: ImageBitmap?,
    onLoadIcon: (String, Int, Int) -> Unit,
    onReleaseIcon: (String) -> Unit,
    onClick: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    languagePickerInitiallyExpanded: Boolean,
) {
    val palette = LocalShioriPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.accent else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AvatarTile(
            letter = group.name,
            index = index,
            selected = selected,
            iconUrl = activeSource.iconUrl,
            iconBytes = iconBytes,
            onLoadIcon = onLoadIcon,
            onReleaseIcon = onReleaseIcon,
        )
        WText(
            group.name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) palette.onAccent else palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        SourceLanguageSelector(group.languages, activeSource, selected, onSelectLanguage, languagePickerInitiallyExpanded)
    }
}

@Composable
internal fun SourceLanguageSelector(
    languages: List<Source>,
    activeSource: Source,
    selected: Boolean,
    onSelectLanguage: (String) -> Unit,
    initiallyExpanded: Boolean,
) {
    val palette = LocalShioriPalette.current
    val observeSize = LocalPopoverSizeObserver.current
    var expanded by remember(languages) { mutableStateOf(initiallyExpanded) }
    val multiple = languages.size > 1
    val fieldInteractions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val fieldShape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = if (expanded && multiple) 0.dp else 10.dp, bottomEnd = if (expanded && multiple) 0.dp else 10.dp)
    val fieldText = if (selected && !expanded) palette.onAccent else palette.text
    val fieldWidth = 60.dp // Code, chevron/check and compact padding; identical field/menu width.
    Box(
        Modifier.width(fieldWidth).height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(if (multiple) Modifier.clickable(interactionSource = fieldInteractions, indication = null, role = Role.Button) { expanded = !expanded } else Modifier)
            .semantics { contentDescription = "${activeSource.name} language: ${activeSource.displayLanguageLabel()}" },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(32.dp).clip(fieldShape)
                .then(if (multiple) Modifier.indication(fieldInteractions, androidx.compose.material3.ripple()) else Modifier),
            shape = fieldShape,
            color = if (expanded) palette.surface else if (selected) Color.White.copy(alpha = 0.16f) else palette.raised,
            contentColor = fieldText,
            border = if (selected && !expanded) null else androidx.compose.foundation.BorderStroke(1.dp, palette.controlBorder),
        ) {
            // One language: the code alone, centred. Several: 10dp before the code, the chevron 8dp from the right edge.
            Row(
                modifier = Modifier.fillMaxSize().then(if (multiple) Modifier.padding(start = 10.dp, end = 8.dp) else Modifier.padding(horizontal = 4.dp)),
                horizontalArrangement = if (multiple) Arrangement.Start else Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WText(
                    activeSource.compactLanguageCode(),
                    modifier = if (multiple) Modifier.weight(1f) else Modifier,
                    style = MaterialTheme.typography.labelSmall,
                    color = fieldText,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
                if (multiple) {
                    val reducedMotion = rememberReducedMotion()
                    val chevronTurn by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 200),
                        label = "language-chevron",
                    )
                    val chevron = remember { ShioriIcons.chevronDown(strokeWidth = 2.4f) }
                    val chevronColor = if (selected && !expanded) palette.onAccent else if (palette.isDark) Color(0xFFFFCAD4) else palette.accent
                    ShioriIcon(chevron, Modifier.graphicsLayer { rotationZ = chevronTurn }, size = 14.dp, tint = chevronColor)
                }
            }
        }
        if (expanded && multiple) {
            val density = LocalDensity.current
            val shadowColor = if (palette.isDark) Color.Black.copy(alpha = 0.45f) else palette.text.copy(alpha = 0.12f)
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, with(density) { 38.dp.roundToPx() - 1 }),
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
            ) {
                Surface(
                    modifier = Modifier
                        .width(fieldWidth)
                        .height((languages.size * 36).coerceAtMost(280).dp)
                        .onSizeChanged { observeSize("language", it) }
                        .shadow(12.dp, RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp), ambientColor = shadowColor, spotColor = shadowColor),
                    shape = RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp),
                    color = palette.surface,
                    contentColor = palette.text,
                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.controlBorder),
                ) {
                    val languageScrollState = rememberScrollState()
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxWidth().verticalScroll(languageScrollState)) {
                        languages.forEach { language ->
                            val isActive = language.id == activeSource.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .clickable(role = Role.Button) {
                                        expanded = false
                                        onSelectLanguage(language.id)
                                    }
                                    .semantics {
                                        this.selected = isActive
                                        contentDescription = language.displayLanguageLabel()
                                    }
                                    // The same insets as the field, so the codes and the check line up with it.
                                    .padding(start = 10.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WText(
                                    language.compactLanguageCode(),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isActive) ShioriIcon(remember { ShioriIcons.check(strokeWidth = 3f) }, size = 14.dp, tint = palette.accent)
                            }
                        }
                        }
                        VerticalOverflowFades(languageScrollState.canScrollBackward, languageScrollState.canScrollForward, palette.surface, Modifier.matchParentSize(), fadeSize = 18.dp)
                    }
                }
            }
        }
    }
}

private fun Source.compactLanguageCode(): String = when (lang.lowercase()) {
    "zh-hans" -> "ZH-S"
    "zh-hant" -> "ZH-T"
    else -> lang.uppercase()
}

private fun Source.displayLanguageLabel(): String {
    val code = lang.uppercase()
    if (lang.equals("all", ignoreCase = true)) return "All languages · $code"
    val languageName = java.util.Locale.forLanguageTag(lang.replace('_', '-')).getDisplayLanguage(java.util.Locale.ENGLISH)
    return if (languageName.isBlank() || languageName.equals("und", ignoreCase = true)) code else "$languageName · $code"
}

internal fun displayOutputPath(path: String): String {
    val normalized = path.replace('\\', '/')
    val home = System.getProperty("user.home", "").replace('\\', '/').trimEnd('/')
    return when {
        normalized == "~" || normalized.startsWith("~/") -> normalized
        home.isNotBlank() && normalized == home -> "~"
        home.isNotBlank() && normalized.startsWith("$home/") -> "~/${normalized.removePrefix("$home/")}"
        else -> normalized
    }
}

@Composable
private fun MainPane(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit, modifier: Modifier = Modifier) {
    PaneCard(modifier) {
        when {
            state.isLoadingSource -> LoadingBlock("Loading source…", Modifier.fillMaxSize())
            state.error != null -> ErrorContent(state.error, state.errorDetails, onEvent)
            state.sources.none { !it.isLocalSource() } -> EmptyContent(
                title = "No sources yet",
                body = "Add a repository and install an extension to browse manga.",
                action = "Manage repositories",
                onAction = { onEvent(WorkbenchEvent.OpenRepositoryManager) },
            )
            state.selectedManga != null -> MangaDetailPane(state, onEvent)
            else -> BrowsePane(state, onEvent)
        }
    }
}

@Composable
private fun ErrorContent(error: WorkbenchError, details: String?, onEvent: (WorkbenchEvent) -> Unit) {
    val (title, message) = when (error) {
        WorkbenchError.FETCH_FAILED -> "Fetch failed" to "Could not fetch this content. Check the source and try again."
        WorkbenchError.RATE_LIMITED -> "Rate limited" to "This source is making you wait. Try again in a moment."
        WorkbenchError.EXTENSION_FAILED -> "Extension failed to load" to "The source extension did not respond. Try reloading it."
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        EmptyHint(title, details ?: message)
        PrimaryButton("Retry", { onEvent(WorkbenchEvent.Retry) }, Modifier.align(Alignment.CenterHorizontally), height = 46.dp)
    }
}

@Composable
private fun EmptyContent(title: String, body: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        EmptyHint(title, body)
        PrimaryButton(action, onAction, Modifier.align(Alignment.CenterHorizontally), height = 46.dp)
    }
}

@Composable
private fun BrowsePane(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val reveals = LocalWorkbenchReveals.current
    val palette = LocalShioriPalette.current
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                WText("Browse", style = MaterialTheme.typography.titleMedium, color = palette.text)
                WText(
                    if (state.searchQuery.isBlank()) "Popular manga" else "Results for “${state.searchQuery}”",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted,
                )
            }
            SegmentedTrack(
                selectedIndex = if (state.browseMode == BrowseMode.POPULAR) 0 else 1,
                optionCount = 2,
                modifier = Modifier.width(220.dp),
            ) {
                SegmentedOption("Popular", state.browseMode == BrowseMode.POPULAR, { onEvent(WorkbenchEvent.SetBrowseMode(BrowseMode.POPULAR)) }, Modifier.weight(1f))
                SegmentedOption("Latest", state.browseMode == BrowseMode.LATEST, { onEvent(WorkbenchEvent.SetBrowseMode(BrowseMode.LATEST)) }, Modifier.weight(1f))
            }
        }
        TextDivider()
        when {
            state.mangaResults.isEmpty() && state.isLoading -> LoadingBlock("Loading manga…", Modifier.weight(1f))
            state.mangaResults.isEmpty() -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                EmptyHint(
                    title = if (state.searchQuery.isBlank()) "No manga found" else "No results",
                    body = if (state.searchQuery.isBlank()) "Try another source or refresh the list." else "Try a different title or clear your search.",
                )
                if (state.searchQuery.isNotBlank()) {
                    SecondaryButton("Clear search", { onEvent(WorkbenchEvent.SearchChanged("")) }, Modifier.align(Alignment.CenterHorizontally))
                }
            }
            else -> {
                val gridState = rememberLazyGridState()
                CaptureRevealViewport(reveals.browse, gridState)
                // Observe the actual viewport, not lazy-grid prefetch composition.
                LaunchedEffect(gridState, state.selectedSourceId) {
                    var retained = emptySet<String>()
                    try {
                        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet() }
                            .distinctUntilChanged().collect { visible ->
                                (retained - visible).forEach {
                                    onEvent(WorkbenchEvent.ReleaseMangaMetadata(it))
                                    onEvent(WorkbenchEvent.ReleaseMangaChapterCount(it))
                                }
                                (visible - retained).forEach {
                                    onEvent(WorkbenchEvent.LoadMangaMetadata(it))
                                    onEvent(WorkbenchEvent.LoadMangaChapterCount(it))
                                }
                                retained = visible
                            }
                    } finally {
                        retained.forEach {
                            onEvent(WorkbenchEvent.ReleaseMangaMetadata(it))
                            onEvent(WorkbenchEvent.ReleaseMangaChapterCount(it))
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 200.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.mangaResults, key = Manga::id) { manga ->
                            Box(Modifier.fillMaxWidth().revealItem(reveals.browse, manga.id, reveals.reducedMotion)) {
                            MangaResultCard(
                                manga = manga,
                                coverBytes = manga.coverUrl?.let(state.remoteImages::get),
                                onLoadCover = { url, width, height -> onEvent(WorkbenchEvent.LoadRemoteImage(url, width, height)) },
                                onReleaseCover = { onEvent(WorkbenchEvent.ReleaseRemoteImage(it)) },
                                isLoading = state.loadingMangaId == manga.id,
                                chapterCount = state.mangaChapterCounts[manga.id],
                                countFailed = manga.id in state.failedMangaChapterCounts,
                                onClick = { onEvent(WorkbenchEvent.OpenManga(manga.id)) },
                            )
                            }
                        }
                        if (state.canLoadMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                SecondaryButton("Load more", { onEvent(WorkbenchEvent.LoadMore) }, Modifier.fillMaxWidth(), enabled = !state.isLoading, loading = state.isLoading)
                            }
                        }
                    }
                    VerticalOverflowFades(gridState.canScrollBackward, gridState.canScrollForward, palette.surface, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun MangaResultCard(
    manga: Manga,
    coverBytes: ImageBitmap?,
    onLoadCover: (String, Int, Int) -> Unit,
    onReleaseCover: (String) -> Unit,
    isLoading: Boolean,
    chapterCount: Int?,
    countFailed: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val cardShape = RoundedCornerShape(14.dp)
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val actionColor by animateColorAsState(
        if (palette.isDark) { if (hovered) Color(0xFFFFF1F5) else Color(0xFFFFCAD4) }
        else { if (hovered) Color(0xFF8F3354) else Color(0xFFB4436A) }, tween(150), label = "open-manga-color",
    )
    val arrowOffset by animateDpAsState(if (hovered) 2.dp else 0.dp, tween(150), label = "open-manga-arrow")
    val glassHighlight = Color.White.copy(alpha = if (palette.isDark) { if (hovered) 0.075f else 0.035f } else { if (hovered) 0.85f else 0.6f })
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(152.dp)
            .controlShadow(palette, cardShape)
            .clip(cardShape)
            .hoverable(interactions)
            .clickable(interactionSource = interactions, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().background(palette.raised.copy(alpha = 0.8f))
                .background(Brush.verticalGradient(listOf(glassHighlight, Color.Transparent))),
            shape = cardShape,
            color = Color.Transparent,
            contentColor = palette.text,
            border = androidx.compose.foundation.BorderStroke(1.dp, Brush.verticalGradient(listOf(
                if (palette.isDark) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.95f),
                palette.controlBorder.copy(alpha = 0.4f),
            ))),
        ) {
            Row(Modifier.fillMaxSize().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    MangaCover(manga, coverBytes, onLoadCover, onReleaseCover, compact = false)
                    Column(Modifier.weight(1f).fillMaxHeight().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        WText(manga.title, style = MaterialTheme.typography.titleSmall.copy(fontFamily = FigtreeFamily), color = palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        manga.knownAuthor()?.let { author ->
                            WText(author, style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        when {
                            chapterCount != null -> WText("$chapterCount ${if (chapterCount == 1) "chapter" else "chapters"}", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = palette.textMuted)
                            !countFailed -> SkeletonLine(Modifier.padding(top = 3.dp).width(72.dp).height(10.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        // The card pads 14dp; 4dp more keeps the arrow, with its 2dp hover nudge, at least 16dp from the card edge.
                        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WText("Open manga", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, color = actionColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            WText("→", Modifier.offset(x = arrowOffset), style = MaterialTheme.typography.labelMedium, color = actionColor, maxLines = 1)
                        }
                    }
            }
        }
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(16.dp),
                color = palette.accent,
                trackColor = palette.divider,
                strokeWidth = 2.dp,
            )
        }
    }
}

private fun Manga.knownAuthor(): String? = author?.trim()?.takeIf {
    it.isNotEmpty() && !it.equals("unknown author", ignoreCase = true) && !it.equals("unknown", ignoreCase = true)
}

@Composable
private fun MangaDetailPane(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val reveals = LocalWorkbenchReveals.current
    val manga = state.selectedManga ?: return
    val palette = LocalShioriPalette.current
    val sourceName = state.sources.firstOrNull { it.id == manga.sourceId }?.name ?: "Unknown source"
    val savedCount = state.chapters.count { it.id in state.savedChapterIds }
    val orderedChapters = remember(state.chapters, state.sortAscending) {
        state.chapters.sortedWith(
            if (state.sortAscending) compareBy<Chapter> { it.number } else compareByDescending<Chapter> { it.number },
        )
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(Modifier.width(88.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MangaCover(
                    manga = manga,
                    bytes = manga.coverUrl?.let(state.remoteImages::get),
                    onLoad = { url, width, height -> onEvent(WorkbenchEvent.LoadRemoteImage(url, width, height)) },
                    onRelease = { onEvent(WorkbenchEvent.ReleaseRemoteImage(it)) },
                )
                FlatBackButton { onEvent(WorkbenchEvent.BackToBrowse) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                WText(
                    manga.title,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    manga.knownAuthor()?.let { author ->
                        WText(author, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                        WText("·", color = palette.textMuted)
                    }
                    WText(sourceName, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    WText("·", color = palette.textMuted)
                    WText("${state.chapters.size} chapters", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    if (savedCount > 0) {
                        WText("·", color = palette.textMuted)
                        WText("$savedCount on $thisDeviceName", style = MaterialTheme.typography.bodySmall, color = if (palette.isDark) palette.pillTintText else palette.accent, maxLines = 1)
                    }
                }
                WText(
                    manga.description ?: "No synopsis available.",
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    color = palette.text2,
                    maxLines = if (state.synopsisExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if ((manga.description?.length ?: 0) > 96) {
                    SmallAction(
                        text = if (state.synopsisExpanded) "Show less" else "More",
                        onClick = { onEvent(WorkbenchEvent.ToggleSynopsis) },
                    )
                }
            }
        }
        TextDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WText("${state.selectedChapterIds.size} of ${state.chapters.size} selected", style = MaterialTheme.typography.bodyMedium, color = palette.text)
            Spacer(Modifier.weight(1f))
            ActionTrack {
                SmallAction("Select range…", { onEvent(WorkbenchEvent.OpenRangeDialog) })
                SmallAction("All", { onEvent(WorkbenchEvent.SelectAll) })
                SmallAction("None", { onEvent(WorkbenchEvent.SelectNone) })
            }
        }
        TextDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 18.dp, top = 7.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WText("Chapters", style = MaterialTheme.typography.labelLarge, color = palette.text2)
            Spacer(Modifier.weight(1f))
            SecondaryButton(
                text = if (state.sortAscending) "Number ↑" else "Number ↓",
                onClick = { onEvent(WorkbenchEvent.ToggleSort) },
                height = 44.dp,
            )
        }
        val chapterListState = rememberLazyListState()
        CaptureRevealViewport(reveals.chapters, chapterListState)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = chapterListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(orderedChapters, key = Chapter::id) { chapter ->
                    Box(Modifier.fillMaxWidth().revealItem(reveals.chapters, chapter.id, reveals.reducedMotion)) {
                        ChapterRow(
                            chapter = chapter,
                            selected = chapter.id in state.selectedChapterIds,
                            saved = chapter.id in state.savedChapterIds,
                            reserveSavedSlot = savedCount > 0,
                            onRead = { onEvent(WorkbenchEvent.OpenReader(manga.id, chapter.id)) },
                        ) {
                            onEvent(WorkbenchEvent.ToggleChapter(chapter.id))
                        }
                    }
                }
            }
            VerticalOverflowFades(chapterListState.canScrollBackward, chapterListState.canScrollForward, palette.surface, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun FlatBackButton(onClick: () -> Unit) {
    val palette = LocalShioriPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val fill = when {
        pressed -> palette.accent.copy(alpha = 0.14f)
        hovered -> palette.raised
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(fill)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Back to manga list" },
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val chevron = Path().apply {
                moveTo(size.width * 0.65f, size.height * 0.2f)
                lineTo(size.width * 0.35f, size.height * 0.5f)
                lineTo(size.width * 0.65f, size.height * 0.8f)
            }
            drawPath(chevron, palette.text2, style = Stroke(1.75.dp.toPx()))
        }
        WText("Back", style = MaterialTheme.typography.labelMedium, color = palette.text2)
    }
}

@Composable
private fun ChapterRow(
    chapter: Chapter,
    selected: Boolean,
    saved: Boolean,
    /** Keeps a 32dp column at the right so the checks line up once any chapter of the manga is saved. */
    reserveSavedSlot: Boolean,
    onRead: () -> Unit,
    onToggle: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.rowSelected else androidx.compose.ui.graphics.Color.Transparent)
            .hoverable(interactions)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .padding(start = 3.dp, end = if (reserveSavedSlot) 8.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        CheckControl(checked = selected, onCheckedChange = { onToggle() })
        WText(
            formatChapterNumber(chapter.number),
            modifier = Modifier.width(38.dp),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = palette.textMuted,
        )
        WText(
            chapter.name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        chapter.scanlator?.let { scanlator ->
            WText(scanlator, modifier = Modifier.widthIn(max = 118.dp), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hovered) {
            Box(
                Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(palette.accent)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(role = Role.Button, onClick = onRead)
                    .semantics { contentDescription = "Read ${chapter.name}" }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                WText("Read", style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = palette.onAccent, maxLines = 1)
            }
        }
        if (saved) {
            Box(Modifier.size(32.dp).semantics { contentDescription = "On $thisDeviceName" }, contentAlignment = Alignment.Center) {
                ShioriIcon(ShioriIcons.Check, size = 14.dp, tint = if (palette.isDark) palette.pillTintText else palette.accent)
            }
        } else if (reserveSavedSlot) {
            Spacer(Modifier.size(32.dp))
        }
    }
}

@Composable
private fun ExportPane(
    state: WorkbenchUiState,
    onEvent: (WorkbenchEvent) -> Unit,
    modifier: Modifier = Modifier,
    kindlePickerInitiallyExpanded: Boolean = false,
) {
    WorkbenchRightPane(state, onEvent, modifier, kindlePickerInitiallyExpanded)
}

@Composable
internal fun StepperButton(
    label: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val background = when {
        !enabled -> Color.Transparent
        pressed -> palette.accent.copy(alpha = 0.24f)
        hovered -> palette.accent.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(background)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        WText(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (enabled) palette.text2 else palette.textFaint,
        )
    }
}

@Composable
internal fun KindlePicker(selected: KindleModel, onSelect: (String) -> Unit, initiallyExpanded: Boolean = false) {
    val palette = LocalShioriPalette.current
    val density = LocalDensity.current
    val observeSize = LocalPopoverSizeObserver.current
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fieldShape = RoundedCornerShape(
                topStart = 12.dp,
                topEnd = 12.dp,
                bottomEnd = if (expanded) 0.dp else 12.dp,
                bottomStart = if (expanded) 0.dp else 12.dp,
            )
            val menuShape = RoundedCornerShape(
                topStart = 0.dp,
                topEnd = 0.dp,
                bottomEnd = 12.dp,
                bottomStart = 12.dp,
            )
            val fieldInteractionSource = remember { MutableInteractionSource() }
            val fieldHovered by fieldInteractionSource.collectIsHoveredAsState()
            val fieldPressed by fieldInteractionSource.collectIsPressedAsState()
            LaunchedEffect(initiallyExpanded, fieldInteractionSource) {
                if (initiallyExpanded) fieldInteractionSource.emit(HoverInteraction.Enter())
            }
            val fieldColor = when {
                fieldPressed -> palette.accent.copy(alpha = 0.12f)
                fieldHovered -> palette.raised
                else -> palette.surface
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .controlShadow(palette, fieldShape)
                    .clip(fieldShape)
                    .clickable(
                        interactionSource = fieldInteractionSource,
                        indication = null,
                        role = Role.Button,
                    ) { expanded = !expanded },
                shape = fieldShape,
                color = fieldColor,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.controlBorder),
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        WText(selected.displayName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        WText("${formatInches(selected.screenInches)}″ · ${selected.widthPx} × ${selected.heightPx}", style = MaterialTheme.typography.bodySmall, color = palette.textFaint, maxLines = 1)
                    }
                    WText("⌄", style = MaterialTheme.typography.titleSmall, color = palette.textMuted)
                }
            }
            if (expanded) {
                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(0, with(density) { 56.dp.roundToPx() }),
                    onDismissRequest = { expanded = false },
                    properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
                ) {
                    val shadowColor = if (palette.isDark) Color.Black.copy(alpha = 0.45f) else palette.text.copy(alpha = 0.12f)
                    Surface(
                        modifier = Modifier
                            .width(maxWidth)
                            .onSizeChanged { observeSize("kindle", it) }
                            .shadow(if (palette.isDark) 28.dp else 24.dp, menuShape, ambientColor = shadowColor, spotColor = shadowColor)
                            .heightIn(max = 360.dp),
                        shape = menuShape,
                        color = palette.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, palette.controlBorder),
                    ) {
                        val kindleScrollState = rememberScrollState()
                        Box(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                            Column(
                                modifier = Modifier.fillMaxWidth().verticalScroll(kindleScrollState).padding(vertical = 4.dp),
                            ) {
                                KindlePresets.all.groupBy { it.family }.forEach { (_, models) ->
                                    models.sortedByDescending(KindleModel::year).forEach { model ->
                                        DropdownMenuItem(
                                            text = {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    WText(model.displayName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = palette.text)
                                                    if (model.id == "kindle-2024") Pill("Default", background = palette.pillTint, color = palette.pillTintText)
                                                }
                                            },
                                            onClick = {
                                                onSelect(model.id)
                                                expanded = false
                                            },
                                        )
                                    }
                                }
                            }
                            VerticalOverflowFades(kindleScrollState.canScrollBackward, kindleScrollState.canScrollForward, palette.surface, Modifier.matchParentSize())
                        }
                    }
                }
            }
        }
    }
}

private fun formatChapterNumber(number: Double): String =
    if (number.isFinite()) BigDecimal.valueOf(number).stripTrailingZeros().toPlainString() else number.toString()

private fun formatInches(size: Double): String =
    if (size == size.toInt().toDouble()) size.toInt().toString() else size.toString()
