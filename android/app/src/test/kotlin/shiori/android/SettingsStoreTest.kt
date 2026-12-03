package shiori.android

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import shiori.android.settings.DataStoreSettings
import shiori.android.settings.PageOrder
import shiori.android.settings.ShioriSettings
import shiori.android.settings.ThemeMode
import java.io.File
import kotlin.test.assertEquals

class SettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private suspend fun <T> withStore(file: File, block: suspend (DataStoreSettings) -> T): T {
        val job = Job()
        val scope = CoroutineScope(job + Dispatchers.IO)
        return try {
            block(DataStoreSettings(PreferenceDataStoreFactory.create(scope = scope) { file }, scope))
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun `defaults, then what was saved`() = runBlocking {
        val file = File(folder.root, "settings.preferences_pb")
        val changed = ShioriSettings(ThemeMode.DARK, PageOrder.LEFT_TO_RIGHT, false, false, false, false)
        withStore(file) { store ->
            assertEquals(ShioriSettings(), store.settings.filterNotNull().first())
            store.update { changed }
        }
        withStore(file) { assertEquals(changed, it.settings.filterNotNull().first()) }
    }
}
