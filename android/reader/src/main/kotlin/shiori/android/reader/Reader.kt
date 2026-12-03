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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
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
import androidx.lifecycle.viewmodel.compose.viewModel
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori

/**
 * The reader. [initialChapterId] null means the first chapter. What it shows is held in the nearest
 * ViewModelStore, so it survives other screens on top and folding; the open chapter and page also
 * survive process death.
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
    var controls by rememberSaveable { mutableStateOf(true) }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    val chapters by content.chapters.collectAsStateWithLifecycle()
    val error by content.chaptersError.collectAsStateWithLifecycle()
    val action by content.chaptersAction.collectAsStateWithLifecycle()
    val returns by content.networkReturns.collectAsStateWithLifecycle()

    val appContext = LocalContext.current.applicationContext
    val held = viewModel { HeldReader(appContext) }
    val reader = rememberSaveable(
        content, initialChapterId,
        saver = listSaver(save = { listOf(it.wantedChapter, it.page) }, restore = { held.reader(content, initialChapterId, it[0] as String?, it[1] as Int) }),
    ) { held.reader(content, initialChapterId, initialChapterId, 0) }
    val animations = rememberCoroutineScope()
    reader.chapters = chapters
    reader.rightToLeft = settings.rightToLeft
    reader.reducedMotion = LocalReducedMotion.current
    val layout = LocalWindowLayout.current
    val density = LocalDensity.current
    reader.frame = remember(layout, settings, density) { readerFrame(layout, settings.twoPagesWhenWide, settings.rightToLeft, density) }
    DisposableEffect(reader, animations) {
        reader.animations = animations
        onDispose(reader::leave)
    }
    LaunchedEffect(reader, reader.loadKey) { reader.loadPages() }
    LaunchedEffect(reader, returns) { reader.networkReturned(returns) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(reader, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            reader.showAgain()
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

    // Without pages to read the other chapters stay in reach.
    val controlsVisible = controls || reader.chapter == null || reader.load is ChapterLoad.Failed
    SystemBars(hidden = !controlsVisible && !listOpen)
    KeepScreenOn(settings.keepScreenOn)
    TurnWithVolumeKeys(settings.volumeKeys && !listOpen, ::turn)

    val focus = remember { FocusRequester() }
    val readable = reader.chapter != null
    LaunchedEffect(controls, listOpen, readable) { if (!listOpen && readable) focus.requestFocus() }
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
        if (chapters.isNullOrEmpty()) {
            NoChapter(reader, content, loaded = chapters != null, error, onBack, onOpenSettings)
        } else {
            Box(if (listOpen) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
                if (readable) {
                    // The half of a bent screen without pages.
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { controls = !controls } })
                    Pager(
                        reader,
                        controlsVisible = controlsVisible,
                        onToggleControls = { controls = !controls },
                        onTurn = ::turn,
                        onDragTurn = ::hideControls,
                        onBack = onBack,
                        Modifier.focusRequester(focus),
                    )
                } else {
                    MissingChapter(reader, content, error)
                }
                Controls(reader, controlsVisible, onBack, { listOpen = true }, onOpenSettings)
            }
            ChapterPanel(
                open = listOpen,
                chapters = chapters,
                error = error,
                help = action?.label ?: "Try again",
                currentId = reader.chapter?.id,
                savedLabel = settings.savedLabel,
                onClose = { listOpen = false },
                onOpenChapter = {
                    if (it != reader.chapter?.id) reader.openChapter(it)
                    listOpen = false
                },
                onDownload = content::download,
                onHelp = { action?.let { reader.help(it, content::retryChapters) } ?: content.retryChapters() },
            )
        }
    }
}

/** The chapter asked for is not among the chapters, for example when only the saved ones are known. */
@Composable
private fun MissingChapter(reader: ReaderState, content: ReaderContent, error: String?) = Message(reader) {
    if (error != null) ChaptersFailure(reader, content, "Couldn’t open this chapter", error)
    else EmptyState(ShioriIcons.Book, "Chapter not found", "The source no longer lists this chapter.", actionLabel = "Try again", onAction = content::retryChapters)
}

@Composable
private fun ChaptersFailure(reader: ReaderState, content: ReaderContent, title: String, error: String) {
    val action by content.chaptersAction.collectAsStateWithLifecycle()
    Failure(reader, title, error, action, content::retryChapters)
}

@Composable
private fun NoChapter(reader: ReaderState, content: ReaderContent, loaded: Boolean, error: String?, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    when {
        loaded -> Message(reader) { EmptyState(ShioriIcons.Book, "No chapters", "The source lists no chapters for this manga.") }
        error != null -> Message(reader) { ChaptersFailure(reader, content, "Couldn’t load the chapters", error) }
        else -> Loading("Loading chapters")
    }
    ScreenHeader(content.mangaTitle, onBack = onBack, actions = {
        ShioriIconButton(ShioriIcons.Sliders, "Reading settings", onOpenSettings)
    })
}
