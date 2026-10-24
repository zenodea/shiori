package shiori.app

import java.nio.file.Files
import java.nio.file.Path
import shiori.core.ExportRoute
import shiori.core.KindlePresets
import kotlin.test.assertEquals
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkbenchSettingsStoreTest {
    @Test
    fun `all export preferences survive a fresh store instance`() {
        val directory = Files.createTempDirectory("shiori-settings-roundtrip")
        try {
            val path = directory.resolve("nested/settings.json")
            val saved = WorkbenchSettings(
                lastKindleModelId = KindlePresets.all.last().id,
                lastRoute = ExportRoute.USB,
                chaptersPerFile = 17,
                outputDirectory = directory.resolve("漫画 Exports").toString(),
                cropPageMargins = false,
            )
            WorkbenchSettingsStore(path).save(saved)
            assertEquals(saved, WorkbenchSettingsStore(path).load())
            Files.list(path.parent).use { assertEquals(listOf("settings.json"), it.map { p -> p.fileName.toString() }.toList()) }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test
    fun `missing corrupt and non-object settings fall back safely`() {
        val directory = Files.createTempDirectory("shiori-settings-corrupt")
        try {
            val path = directory.resolve("settings.json")
            val store = WorkbenchSettingsStore(path)
            assertEquals(WorkbenchSettings(), store.load())
            for (content in listOf("{broken", "[]", "null", "42")) {
                Files.writeString(path, content)
                assertEquals(WorkbenchSettings(), store.load(), content)
            }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test
    fun `invalid individual fields do not discard other valid settings`() {
        val directory = Files.createTempDirectory("shiori-settings-fields")
        try {
            val path = directory.resolve("settings.json")
            Files.writeString(path, """{"lastKindleModelId":{},"lastRoute":"USB","chaptersPerFile":0,"outputDirectory":true,"cropPageMargins":false,"futureField":[1,2]}""")
            val value = WorkbenchSettingsStore(path).load()
            assertEquals(KindlePresets.default.id, value.lastKindleModelId)
            assertEquals(ExportRoute.USB, value.lastRoute)
            assertEquals(1, value.chaptersPerFile)
            assertEquals(defaultOutputDirectory().toString(), value.outputDirectory)
            assertFalse(value.cropPageMargins)
            Files.writeString(path, """{"lastKindleModelId":"removed","lastRoute":"not-a-route","chaptersPerFile":{},"outputDirectory":" ","cropPageMargins":[]} """)
            assertEquals(WorkbenchSettings(), WorkbenchSettingsStore(path).load())
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test
    fun `settings use platform locations and reject relative XDG config roots`() {
        val home = "/home/example"
        assertEquals(Path.of("$home/Library/Application Support/Shiori/settings.json"), WorkbenchSettingsStore.settingsPath(null, "Mac OS X", home, "/ignored"))
        assertEquals(Path.of("/custom/config/shiori/settings.json"), WorkbenchSettingsStore.settingsPath(null, "Linux", home, "/custom/config"))
        for (xdg in listOf(null, "", "relative/config")) {
            assertEquals(Path.of("$home/.config/shiori/settings.json"), WorkbenchSettingsStore.settingsPath(null, "Linux", home, xdg))
        }
        assertEquals(Path.of("/tmp/isolated/settings.json"), WorkbenchSettingsStore.settingsPath("/tmp/isolated", "Linux", home, "/custom"))
    }

    @Test
    fun `unwritable settings location is nonfatal and leaves no temporary files`() {
        val directory = Files.createTempDirectory("shiori-settings-blocked")
        try {
            val blocker = directory.resolve("not-a-directory")
            Files.writeString(blocker, "preserve me")
            WorkbenchSettingsStore(blocker.resolve("settings.json")).save(WorkbenchSettings())
            assertEquals("preserve me", Files.readString(blocker))
            Files.list(directory).use { assertEquals(1L, it.count()) }
        } finally { directory.toFile().deleteRecursively() }
    }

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
