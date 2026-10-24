package shiori.app

import kotlinx.coroutines.flow.StateFlow
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchUiState

interface WorkbenchController : AutoCloseable {
    val state: StateFlow<WorkbenchUiState>
    fun onEvent(event: WorkbenchEvent)
    override fun close()
}
