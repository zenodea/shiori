package shiori.app

import kotlinx.coroutines.flow.StateFlow
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchUiState
import shiori.app.ui.reader.ReaderSource

interface WorkbenchController : AutoCloseable {
    val state: StateFlow<WorkbenchUiState>
    fun onEvent(event: WorkbenchEvent)

    /** Pages for the reader window; non-null while `state.reader` is set. */
    val readerSource: ReaderSource? get() = null
    override fun close()
}
