package shiori.app

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkbenchSettingsStoreTest {
    @Test
    fun `isolated app data directory keeps settings within the test data root`() {
        val dataDirectory = Files.createTempDirectory("shiori-isolated-settings")
        try {
            assertTrue(WorkbenchSettingsStore.settingsPath(dataDirectory.toString()) == dataDirectory.resolve("settings.json"))
        } finally {
            dataDirectory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `crop page margins preference persists and defaults on for older settings`() {
        val directory = Files.createTempDirectory("shiori-settings-test")
        try {
            val path = directory.resolve("settings.json")
            Files.writeString(path, """{"lastRoute":"SEND_TO_KINDLE"}""")
            val store = WorkbenchSettingsStore(path)
            assertTrue(store.load().cropPageMargins, "crop should default on when loading an older settings file")

            store.save(WorkbenchSettings(cropPageMargins = false))
            assertFalse(store.load().cropPageMargins)

            store.save(WorkbenchSettings(cropPageMargins = true))
            assertTrue(store.load().cropPageMargins)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
