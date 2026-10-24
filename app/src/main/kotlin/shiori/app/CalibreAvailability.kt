package shiori.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import shiori.core.ExportRoute
import shiori.export.CalibreStatus

/** Serialize fresh probes so an older result cannot overwrite a newer one. */
internal class CalibreAvailability(
    private val probe: () -> CalibreStatus,
    private val onStatus: (CalibreStatus) -> Unit,
) {
    private val mutex = Mutex()

    suspend fun refresh(): CalibreStatus = mutex.withLock {
        val status = withContext(Dispatchers.IO) {
            try {
                probe()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CalibreStatus.NotInstalled("Could not check Calibre: ${error.message}. Install Calibre and select USB again, or use Send to Kindle.")
            }
        }
        onStatus(status)
        status
    }

    suspend fun canExport(route: ExportRoute): Boolean =
        route != ExportRoute.USB || refresh() is CalibreStatus.Available
}
