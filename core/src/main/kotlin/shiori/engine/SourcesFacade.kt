package shiori.engine

import kotlinx.coroutines.flow.StateFlow
import shiori.core.Source

/** Everything a mobile UI needs from the component that runs extensions in-process. */
interface SourcesFacade : PagedSourceEngine, RepositoryManager, ExtensionTrust {
    /** Sources of installed, trusted extensions; null until the first load has finished. */
    val installedSources: StateFlow<List<Source>?>
}
