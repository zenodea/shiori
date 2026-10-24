package shiori.app

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import shiori.app.fake.FakeWorkbenchStateHolder
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchScreen
import shiori.app.ui.registerInterFonts
import java.awt.Dimension
import java.io.File
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Window as AwtWindow

fun main(args: Array<String>) {
    val resourceLoader = Thread.currentThread().contextClassLoader ?: object {}.javaClass.classLoader
    registerInterFonts(resourceLoader)
    System.getenv("SHIORI_SCREENSHOTS")?.let { outputDirectory ->
        renderWorkbenchScreenshots(File(outputDirectory))
        kotlin.system.exitProcess(0)
    }
    val fakeMode = args.contains("--fake") || System.getenv("SHIORI_FAKE") == "1"
    application {
        val exitApp: () -> Unit = { exitApplication() }
        val stateHolder: WorkbenchController = remember {
            if (fakeMode) FakeWorkbenchStateHolder() else WorkbenchStateHolder()
        }
        val state by stateHolder.state.collectAsState()
        DisposableEffect(stateHolder) {
            onDispose { stateHolder.close() }
        }
        Window(
            onCloseRequest = { stateHolder.onEvent(WorkbenchEvent.RequestWindowClose) },
            title = "Shiori",
            resizable = true,
            state = rememberWindowState(size = DpSize(1280.dp, 820.dp)),
        ) {
            LaunchedEffect(state.closeWindowRequested) {
                if (state.closeWindowRequested) exitApp()
            }
            LaunchedEffect(Unit) {
                EventQueue.invokeLater {
                    AwtWindow.getWindows().filterIsInstance<Frame>().lastOrNull()?.minimumSize = Dimension(960, 640)
                }
            }
            WorkbenchScreen(state = state, onEvent = stateHolder::onEvent)
        }
    }
}
