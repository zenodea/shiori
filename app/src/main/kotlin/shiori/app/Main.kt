package shiori.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import shiori.app.fake.FakeWorkbenchStateHolder
import shiori.app.ui.LocalAppWindow
import shiori.app.ui.ThemePreference
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchScreen
import shiori.app.ui.reader.HostedReader
import shiori.app.ui.reader.ReaderSettings
import shiori.app.ui.reader.ReaderWindow
import shiori.app.ui.reader.rememberReaderState
import shiori.app.ui.registerInterFonts
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Taskbar
import java.awt.image.BufferedImage
import java.io.File
import java.awt.Window as AwtWindow

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--export-icons") {
        require(args.size == 2) { "Usage: --export-icons <output-directory>" }
        writePackagingIcons(File(args[1]))
        return
    }
    System.setProperty("apple.awt.application.name", "Shiori")
    val resourceLoader = Thread.currentThread().contextClassLoader ?: object {}.javaClass.classLoader
    registerInterFonts(resourceLoader)
    val appIcon = renderShioriAppIcon()
    System.getenv("SHIORI_SCREENSHOTS")?.let { outputDirectory ->
        renderWorkbenchScreenshots(File(outputDirectory))
        kotlin.system.exitProcess(0)
    }
    val fakeMode = args.contains("--fake") || System.getenv("SHIORI_FAKE") == "1"
    application {
        installTaskbarIcon(appIcon.taskbarImage)
        val exitApp: () -> Unit = { exitApplication() }
        val stateHolder: WorkbenchController = remember {
            if (fakeMode) FakeWorkbenchStateHolder() else WorkbenchStateHolder()
        }
        val state by stateHolder.state.collectAsState()
        val dark = when (state.themePreference) {
            ThemePreference.SYSTEM -> isSystemInDarkTheme()
            ThemePreference.DARK -> true
            ThemePreference.LIGHT -> false
        }
        LaunchedEffect(dark) {
            MacWindowAppearance.apply(dark).onFailure { System.err.println("Could not update macOS appearance: ${it.message}") }
        }
        DisposableEffect(stateHolder) {
            onDispose { stateHolder.close() }
        }
        val readerRequest = state.reader
        val readerSource = stateHolder.readerSource
        val readerOpen = readerRequest != null && readerSource != null
        // Decided when the reader opens, so changing the setting never moves a reader that is already open.
        val readerInOwnWindow = remember(readerOpen) { state.readerOwnWindow }
        val readerSettings = ReaderSettings(twoPages = state.readerTwoPages, rightToLeft = state.readerRightToLeft)
        val closeReader = { stateHolder.onEvent(WorkbenchEvent.CloseReader) }
        val windowState = rememberWindowState(size = DpSize(1280.dp, 820.dp))
        // Set while the reader fills the main window: its shortcuts when nothing in the window holds focus.
        var hostedReaderKeys by remember { mutableStateOf<((KeyEvent) -> Boolean)?>(null) }
        Window(
            onCloseRequest = { stateHolder.onEvent(WorkbenchEvent.RequestWindowClose) },
            title = "Shiori",
            icon = appIcon.painter,
            resizable = true,
            state = windowState,
            onKeyEvent = { hostedReaderKeys?.invoke(it) ?: false },
        ) {
            LaunchedEffect(state.closeWindowRequested) {
                if (state.closeWindowRequested) exitApp()
            }
            LaunchedEffect(Unit) {
                EventQueue.invokeLater {
                    AwtWindow.getWindows().filterIsInstance<Frame>().lastOrNull()?.minimumSize = Dimension(960, 640)
                }
            }
            remember(window) { MacWindowAppearance.mergeTitleBar(window) }
            // The workbench stays composed under the reader so its scroll positions survive reading.
            CompositionLocalProvider(LocalAppWindow provides window.takeIf { MacWindowAppearance.windowButtonsInsetDp > 0 }) {
                WorkbenchScreen(state = state, onEvent = stateHolder::onEvent)
            }
            if (readerRequest != null && readerSource != null && !readerInOwnWindow) {
                // The reader covers this window until it is closed.
                val readerState = rememberReaderState(readerSource, readerRequest.chapterId, readerSettings)
                val fullscreen = windowState.placement == WindowPlacement.Fullscreen
                val toggleFullscreen = {
                    windowState.placement =
                        if (windowState.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
                }
                DisposableEffect(readerState) {
                    hostedReaderKeys = { event ->
                        readerState.handleKey(event, windowState.placement == WindowPlacement.Fullscreen, toggleFullscreen, closeReader)
                    }
                    onDispose { hostedReaderKeys = null }
                }
                val mergedTitleBar = MacWindowAppearance.windowButtonsInsetDp > 0
                HostedReader(
                    state = readerState,
                    mangaId = readerRequest.mangaId,
                    savedManga = state.library.manga.firstOrNull { it.manga.id == readerRequest.mangaId },
                    downloadJobs = state.downloadJobs,
                    darkTheme = dark,
                    fullscreen = fullscreen,
                    onToggleFullscreen = toggleFullscreen,
                    onClose = closeReader,
                    onEvent = stateHolder::onEvent,
                    // Takes every click, hover and scroll so nothing reaches the workbench underneath.
                    modifier = Modifier.pointerInput(Unit) {},
                    // macOS hides the window buttons in fullscreen, so the gap is only needed in a window.
                    leadingInset = if (mergedTitleBar && !fullscreen) MacWindowAppearance.windowButtonsInsetDp.dp else 0.dp,
                    // With the merged title bar the top row is the only place to drag the window from.
                    topRowContainer = { row -> if (mergedTitleBar) WindowDraggableArea { row() } else row() },
                )
            }
        }
        if (readerRequest != null && readerSource != null && readerInOwnWindow) {
            ReaderWindow(
                source = readerSource,
                initialChapterId = readerRequest.chapterId,
                settings = readerSettings,
                darkTheme = dark,
                onClose = closeReader,
            )
        }
    }
}

private fun installTaskbarIcon(icon: BufferedImage) {
    runCatching {
        val taskbar = Taskbar.getTaskbar()
        if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) taskbar.iconImage = icon
    }
}
