package shiori.android.reader

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ErrorState
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori

/**
 * The reader. [initialChapterId] null means the first chapter. The open chapter and page belong
 * to the reader and are saved across folding and process death with `rememberSaveable`.
 */
@Composable
fun Reader(
    content: ReaderContent,
    initialChapterId: String?,
    settings: ReaderSettings,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val chapterId = rememberSaveable { mutableStateOf(initialChapterId) }
    val page = rememberSaveable { mutableIntStateOf(0) }
    var controls by rememberSaveable { mutableStateOf(true) }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    val chapters by content.chapters.collectAsStateWithLifecycle()
    val error by content.chaptersError.collectAsStateWithLifecycle()

    val reader = remember(content) { ReaderState(content, scope, chapterId, page) }
    reader.chapters = chapters
    reader.rightToLeft = settings.rightToLeft
    reader.reducedMotion = LocalReducedMotion.current
    val layout = LocalWindowLayout.current
    val density = LocalDensity.current
    reader.frame = remember(layout, settings, density) { readerFrame(layout, settings.twoPagesWhenWide, settings.rightToLeft, density) }
    DisposableEffect(reader) { onDispose(reader::close) }
    LaunchedEffect(reader, reader.loadKey) { reader.loadPages() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(reader, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { reader.loadWindow }.collect(reader::showWindow)
        }
    }

    val accessibility = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    fun hideControls() {
        // With TalkBack the controls stay where they can be found.
        if (accessibility?.isTouchExplorationEnabled != true) controls = false
    }

    fun turn(forward: Boolean) {
        reader.turn(forward)
        hideControls()
    }

    SystemBars(hidden = !controls && !listOpen)
    KeepScreenOn(settings.keepScreenOn)
    TurnWithVolumeKeys(settings.volumeKeys && !listOpen, ::turn)
    OnLowMemory(reader::trimMemory)

    val focus = remember { FocusRequester() }
    LaunchedEffect(controls, listOpen, chapters == null) { if (!listOpen && chapters != null) focus.requestFocus() }
    fun onKey(event: KeyEvent): Boolean {
        val forward = when (event.key) {
            Key.DirectionLeft -> settings.rightToLeft
            Key.DirectionRight -> !settings.rightToLeft
            Key.PageDown, Key.Spacebar -> true
            Key.PageUp -> false
            else -> return false
        }
        if (listOpen) return false
        if (event.type == KeyEventType.KeyDown) turn(forward)
        return true
    }

    val colors = Shiori.colors
    Box(
        modifier
            .fillMaxSize()
            .background(colors.readerBg)
            .drawBehind {
                val radius = 420.dp.toPx()
                drawRect(Brush.radialGradient(0f to colors.glow.copy(alpha = 0.14f), 0.7f to colors.glow.copy(alpha = 0f), center = Offset(size.width / 2, 0f), radius = radius))
            }
            .onKeyEvent(::onKey),
    ) {
        if (reader.chapter == null) {
            NoChapter(reader, content, loaded = chapters != null, error, onBack, onOpenSettings)
        } else {
            Box(if (listOpen) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                // The half of a bent screen without pages.
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { controls = !controls } })
                Pager(
                    reader,
                    controlsVisible = controls,
                    onToggleControls = { controls = !controls },
                    onTurn = ::turn,
                    onDragTurn = ::hideControls,
                    onBack = onBack,
                    Modifier.focusRequester(focus),
                )
                Controls(reader, controls, onBack, { listOpen = true }, onOpenSettings)
            }
            ChapterPanel(
                open = listOpen,
                chapters = chapters,
                error = error,
                currentId = reader.chapter?.id,
                savedLabel = settings.savedLabel,
                onClose = { listOpen = false },
                onOpenChapter = {
                    if (it != reader.chapter?.id) reader.openChapter(it)
                    listOpen = false
                },
                onDownload = content::download,
                onRetry = content::retryChapters,
            )
        }
    }
}

@Composable
private fun NoChapter(reader: ReaderState, content: ReaderContent, loaded: Boolean, error: String?, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    when {
        loaded -> Message(reader) { EmptyState(ShioriIcons.Book, "No chapters", "The source lists no chapters for this manga.") }
        error != null -> Message(reader) { ErrorState("Couldn’t load the chapters", error, onAction = content::retryChapters) }
        else -> Loading("Loading chapters")
    }
    ScreenHeader(content.mangaTitle, onBack = onBack, actions = {
        ShioriIconButton(ShioriIcons.Sliders, "Reading settings", onOpenSettings)
    })
}
