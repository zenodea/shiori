package shiori.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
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
) {
    val dark = when (state.themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    ShioriTheme(darkTheme = dark) {
        PollKindleDeviceWhileFocused { onEvent(WorkbenchEvent.RefreshKindleDevice) }
        val palette = LocalShioriPalette.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TopBar(state, onEvent)
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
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

@Composable
private fun TopBar(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.compose.foundation.Image(
            painter = rememberShioriIconPainter(),
            contentDescription = "Shiori app icon",
            modifier = Modifier.size(30.dp),
        )
        WText("Shiori", style = MaterialTheme.typography.titleSmall, color = palette.text)
        Spacer(Modifier.weight(1f))
        SearchPill(
            query = state.searchQuery,
            isLoading = state.isLoading && !state.isLoadingSource && state.loadingMangaId == null,
            onQueryChange = { onEvent(WorkbenchEvent.SearchChanged(it)) },
            onSubmit = { onEvent(WorkbenchEvent.SubmitSearch) },
            modifier = Modifier.widthIn(min = 220.dp, max = 460.dp).weight(1f),
        )
        Spacer(Modifier.weight(1f))
        ExportsControl(state.exportJobs, state.kindleCopyStates, state.showExportsPopover, onEvent)
        Surface(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) { onEvent(WorkbenchEvent.OpenSettings) }
                .semantics { contentDescription = "Settings" },
            color = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = palette.text2,
        ) {
            Box(contentAlignment = Alignment.Center) {
                WText("☷", style = MaterialTheme.typography.titleMedium, color = palette.text2)
            }
        }
    }
}

@Composable
private fun SearchPill(
    query: String,
    isLoading: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalShioriPalette.current
    val searchShape = RoundedCornerShape(999.dp)
    val searchShadow = palette.accent.copy(alpha = if (palette.isDark) 0.2f else 0.1f)
    Row(
        modifier = modifier
            .shadow(if (palette.isDark) 5.dp else 3.dp, searchShape, ambientColor = searchShadow, spotColor = searchShadow)
            .height(44.dp)
            .clip(searchShape)
            .background(palette.surface)
            .border(1.dp, palette.surfaceBorder, searchShape)
            .padding(start = 14.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WText("⌕", color = palette.textMuted, style = MaterialTheme.typography.titleMedium)
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .onKeyEvent { event ->
                    if (event.key == Key.Enter) {
                        onSubmit()
                        true
                    } else false
                },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.text),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) WText("Search manga", color = palette.textMuted, style = MaterialTheme.typography.bodyMedium)
                    inner()
                }
            },
        )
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
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = sourceScrollState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(sourceGroups, key = { _, group -> "${group.name}-${group.languages.first().id}" }) { index, group ->
                                val selectedSource = group.languages.firstOrNull { it.id == state.selectedSourceId } ?: group.defaultSource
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
private fun SourceLanguageSelector(
    languages: List<Source>,
    activeSource: Source,
    selected: Boolean,
    onSelectLanguage: (String) -> Unit,
    initiallyExpanded: Boolean,
) {
    val palette = LocalShioriPalette.current
    var expanded by remember(languages) { mutableStateOf(initiallyExpanded) }
    val fieldShape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = if (expanded) 0.dp else 10.dp, bottomEnd = if (expanded) 0.dp else 10.dp)
    val fieldText = if (selected && !expanded) palette.onAccent else palette.text
    val fieldWidth = ((languages.maxOfOrNull { it.lang.length } ?: 2) * 6 + 24).coerceIn(48, 80).dp
    Box(
        Modifier.width(fieldWidth).height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { expanded = !expanded }
            .semantics { contentDescription = "Choose ${activeSource.name} language: ${activeSource.displayLanguageLabel()}" },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            shape = fieldShape,
            color = if (expanded) palette.surface else if (selected) Color.White.copy(alpha = 0.16f) else palette.raised,
            contentColor = fieldText,
            border = if (selected && !expanded) null else androidx.compose.foundation.BorderStroke(1.dp, palette.controlBorder),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WText(activeSource.lang.uppercase(), style = MaterialTheme.typography.labelSmall, color = fieldText, maxLines = 1)
                WText("⌄", style = MaterialTheme.typography.labelSmall, color = fieldText)
            }
        }
        if (expanded) {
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
                        .heightIn(max = 280.dp)
                        .shadow(12.dp, RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp), ambientColor = shadowColor, spotColor = shadowColor),
                    shape = RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp),
                    color = palette.surface,
                    contentColor = palette.text,
                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.controlBorder),
                ) {
                    val languageScrollState = rememberScrollState()
                    Box(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        Column(Modifier.fillMaxWidth().verticalScroll(languageScrollState).padding(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        languages.forEach { language ->
                            val isActive = language.id == activeSource.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isActive) palette.accent else Color.Transparent)
                                    .clickable(role = Role.Button) {
                                        expanded = false
                                        onSelectLanguage(language.id)
                                    }
                                    .semantics {
                                        this.selected = isActive
                                        contentDescription = language.displayLanguageLabel()
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WText(
                                    language.lang.uppercase(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isActive) palette.onAccent else palette.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        }
                        VerticalOverflowFades(languageScrollState.canScrollBackward, languageScrollState.canScrollForward, palette.surface, Modifier.fillMaxSize(), fadeSize = 18.dp)
                    }
                }
            }
        }
    }
}

private fun Source.displayLanguageLabel(): String {
    val code = lang.uppercase()
    if (lang.equals("all", ignoreCase = true)) return "All languages ($code)"
    val languageName = java.util.Locale.forLanguageTag(lang.replace('_', '-')).getDisplayLanguage(java.util.Locale.ENGLISH)
    return if (languageName.isBlank() || languageName.equals("und", ignoreCase = true)) code else "$languageName ($code)"
}

private fun displayOutputPath(path: String): String {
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
                            MangaResultCard(
                                manga = manga,
                                coverBytes = manga.coverUrl?.let(state.remoteImages::get),
                                onLoadCover = { url, width, height -> onEvent(WorkbenchEvent.LoadRemoteImage(url, width, height)) },
                                onReleaseCover = { onEvent(WorkbenchEvent.ReleaseRemoteImage(it)) },
                                isLoading = state.loadingMangaId == manga.id,
                                onClick = { onEvent(WorkbenchEvent.OpenManga(manga.id)) },
                            )
                        }
                        if (state.canLoadMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                SecondaryButton("Load more", { onEvent(WorkbenchEvent.LoadMore) }, Modifier.fillMaxWidth())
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
    onClick: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val cardShape = RoundedCornerShape(14.dp)
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val glassHighlight = Color.White.copy(alpha = if (palette.isDark) { if (hovered) 0.075f else 0.035f } else { if (hovered) 0.85f else 0.6f })
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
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
            Row(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MangaCover(manga, coverBytes, onLoadCover, onReleaseCover, compact = true)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    WText(manga.title, style = MaterialTheme.typography.titleSmall, color = palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    manga.knownAuthor()?.let { author ->
                        WText(author, style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1)
                    }
                    WText("Open manga →", style = MaterialTheme.typography.labelMedium, color = palette.accent)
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
    val manga = state.selectedManga ?: return
    val palette = LocalShioriPalette.current
    val sourceName = state.sources.firstOrNull { it.id == manga.sourceId }?.name ?: "Unknown source"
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
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = chapterListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(orderedChapters, key = Chapter::id) { chapter ->
                    ChapterRow(chapter, chapter.id in state.selectedChapterIds) {
                        onEvent(WorkbenchEvent.ToggleChapter(chapter.id))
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
            .height(36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(fill)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Back to manga list" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WText("‹", style = MaterialTheme.typography.titleMedium, color = palette.text2)
        WText("Back", style = MaterialTheme.typography.labelMedium, color = palette.text2)
    }
}

@Composable
private fun ChapterRow(chapter: Chapter, selected: Boolean, onToggle: () -> Unit) {
    val palette = LocalShioriPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.rowSelected else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .padding(start = 3.dp, end = 14.dp),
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
        WText("${chapter.pageCount ?: "–"} pages", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted, maxLines = 1)
    }
}

@Composable
private fun ExportPane(
    state: WorkbenchUiState,
    onEvent: (WorkbenchEvent) -> Unit,
    modifier: Modifier = Modifier,
    kindlePickerInitiallyExpanded: Boolean = false,
) {
    val palette = LocalShioriPalette.current
    val selected = remember(state.chapters, state.selectedChapterIds) {
        state.chapters.filter { it.id in state.selectedChapterIds }
    }
    val parts = remember(selected, state.chaptersPerFile) {
        if (selected.isEmpty()) emptyList() else ExportPlan.planParts(selected, state.chaptersPerFile)
    }
    val exportScrollState = rememberScrollState()
    Box(modifier) {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(exportScrollState).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WText("Export", style = MaterialTheme.typography.titleMedium, color = palette.text)
            Spacer(Modifier.weight(1f))
            WText("${parts.size} ${if (parts.size == 1) "file" else "files"}", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        KindleConnectionStatusLine(state.kindleDeviceStatus)
        KindlePicker(
            state.kindleModel,
            onSelect = { onEvent(WorkbenchEvent.SetKindleModel(it)) },
            initiallyExpanded = kindlePickerInitiallyExpanded,
        )
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            WText("Sending", style = MaterialTheme.typography.labelLarge, color = palette.text)
            SegmentedTrack(
                selectedIndex = if (state.route == ExportRoute.SEND_TO_KINDLE) 0 else 1,
                optionCount = 2,
                modifier = Modifier.fillMaxWidth(),
            ) {
                SegmentedOption("Send to Kindle", state.route == ExportRoute.SEND_TO_KINDLE, { onEvent(WorkbenchEvent.SetRoute(ExportRoute.SEND_TO_KINDLE)) }, Modifier.weight(1f))
                SegmentedOption("USB cable", state.route == ExportRoute.USB, { onEvent(WorkbenchEvent.SetRoute(ExportRoute.USB)) }, Modifier.weight(1f))
            }
            WText(
                if (state.route == ExportRoute.SEND_TO_KINDLE) "Creates EPUB files to upload with Send to Kindle."
                else "Makes Kindle files you copy straight onto the device.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
                maxLines = 2,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth()
                .controlShadow(palette, RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp))
                .background(palette.raised)
                .clickable { onEvent(WorkbenchEvent.SetCropPageMargins(!state.cropPageMargins)) }
                .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CheckControl(
                checked = state.cropPageMargins,
                onCheckedChange = { onEvent(WorkbenchEvent.SetCropPageMargins(it)) },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                WText("Crop page margins", style = MaterialTheme.typography.labelLarge, color = palette.text)
                WText("Trim uniform white or black scan borders", style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 2)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            WText("Chapters per file", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = palette.text)
            StepperButton(
                label = "−",
                description = "Decrease chapters per file",
                enabled = state.chaptersPerFile > 1,
                onClick = { onEvent(WorkbenchEvent.SetChaptersPerFile(state.chaptersPerFile - 1)) },
            )
            Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                WText(state.chaptersPerFile.toString(), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = palette.text, maxLines = 1)
            }
            StepperButton(
                label = "+",
                description = "Increase chapters per file",
                enabled = state.chaptersPerFile < Int.MAX_VALUE,
                onClick = { onEvent(WorkbenchEvent.SetChaptersPerFile(state.chaptersPerFile + 1)) },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WText("Output folder", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = palette.text)
                SecondaryButton("Choose…", { onEvent(WorkbenchEvent.ChooseOutputFolder) }, height = 44.dp)
            }
            SelectionContainer {
                WText(
                    displayOutputPath(state.outputDirectory),
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.text2,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            WText("Files to create", style = MaterialTheme.typography.labelLarge, color = palette.text)
            val filesScrollState = rememberScrollState()
            InsetGroup(modifier = Modifier.fillMaxWidth().heightIn(max = 174.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(max = 174.dp)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(filesScrollState).padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (parts.isEmpty()) {
                        WText("Select chapters to preview files.", Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    } else {
                        parts.forEach { part ->
                            val estimatedMb = part.chapters.sumOf { it.pageCount ?: 20 } * 350_000L
                            Row(
                                modifier = Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(palette.raised).padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WText("▤", style = MaterialTheme.typography.labelLarge, color = palette.accent)
                                WText(part.label.substringBefore(" · "), style = MaterialTheme.typography.labelLarge, color = palette.text, maxLines = 1)
                                WText(part.label.substringAfter(" · "), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1)
                                Spacer(Modifier.weight(1f))
                                WText("~${"%.1f".format(estimatedMb / (1024.0 * 1024.0))} MB", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted, maxLines = 1)
                            }
                        }
                    }
                    }
                    VerticalOverflowFades(filesScrollState.canScrollBackward, filesScrollState.canScrollForward, palette.sunken, Modifier.fillMaxSize(), fadeSize = 16.dp)
                }
            }
        }
        if (state.route == ExportRoute.USB && !state.calibreAvailable) {
            WText(
                state.calibreHelpText ?: "Calibre’s ebook-convert is required for USB export. Install Calibre, or choose Send to Kindle for EPUB.",
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.pillStatus).padding(10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = palette.pillStatusText,
            )
        }
        Spacer(Modifier.weight(1f, fill = false))
        SecondaryButton("Preview pages", { onEvent(WorkbenchEvent.OpenPreview) }, Modifier.fillMaxWidth(), height = 46.dp)
        PrimaryButton(
            text = if (state.route == ExportRoute.SEND_TO_KINDLE) "Export for Send to Kindle" else "Export for USB",
            onClick = { onEvent(WorkbenchEvent.StartExport) },
            modifier = Modifier.fillMaxWidth(),
            enabled = selected.isNotEmpty() && (state.route != ExportRoute.USB || state.calibreAvailable),
            height = 50.dp,
        )
            }
            VerticalOverflowFades(exportScrollState.canScrollBackward, exportScrollState.canScrollForward, palette.bg, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun StepperButton(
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
        !enabled -> palette.sunken
        pressed -> palette.accent.copy(alpha = 0.24f)
        hovered -> palette.accent.copy(alpha = 0.12f)
        else -> palette.surface
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .controlShadow(palette, CircleShape, enabled = enabled)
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
private fun KindlePicker(selected: KindleModel, onSelect: (String) -> Unit, initiallyExpanded: Boolean = false) {
    val palette = LocalShioriPalette.current
    val density = LocalDensity.current
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        WText("Kindle", style = MaterialTheme.typography.labelLarge, color = palette.text)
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
                    .height(44.dp)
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
                    WText(selected.displayName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    WText("⌄", style = MaterialTheme.typography.titleSmall, color = palette.textMuted)
                }
            }
            if (expanded) {
                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(0, with(density) { 44.dp.roundToPx() }),
                    onDismissRequest = { expanded = false },
                    properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
                ) {
                    val shadowColor = if (palette.isDark) Color.Black.copy(alpha = 0.45f) else palette.text.copy(alpha = 0.12f)
                    Surface(
                        modifier = Modifier
                            .width(maxWidth)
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
                            VerticalOverflowFades(kindleScrollState.canScrollBackward, kindleScrollState.canScrollForward, palette.surface, Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        WText(
            "${formatInches(selected.screenInches)}″ · ${selected.widthPx} × ${selected.heightPx}",
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = palette.textMuted,
            maxLines = 1,
        )
    }
}

private fun formatChapterNumber(number: Double): String =
    if (number.isFinite()) BigDecimal.valueOf(number).stripTrailingZeros().toPlainString() else number.toString()

private fun formatInches(size: Double): String =
    if (size == size.toInt().toDouble()) size.toInt().toString() else size.toString()
