package shiori.android

import android.os.Bundle
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.catalog.toRef
import shiori.core.Manga

/** Sources decide how long what they send is, and Android ends an app whose saved state is too large. */
@RunWith(RobolectricTestRunner::class)
@Config(application = ShioriApplication::class)
class SavedStateTest {
    private val manga = Manga(id = "i", sourceId = "1", title = "T", author = "A", coverUrl = "https://a.example/c.jpg", url = "/u")

    @Test fun `a manga is carried as it is`() = assertEquals(manga, manga.toRef().toManga())

    @Test fun `a cover that is the picture itself is not carried`() {
        assertNull(manga.copy(coverUrl = "data:image/png;base64," + "A".repeat(600_000)).toRef().coverUrl)
        assertNull(manga.copy(coverUrl = "data:image/png;base64,AAAA").toRef().coverUrl)
        assertNull(manga.copy(coverUrl = "https://a.example/" + "A".repeat(600_000)).toRef().coverUrl)
    }

    @Test fun `a route stays small`() {
        val endless = "\ud83d\ude00".repeat(300_000)
        val ref = manga.copy(title = endless, author = endless, coverUrl = "https://a.example/$endless", description = endless).toRef()
        assertTrue(Json.encodeToString(ref).length < 2_000)
        assertTrue(!ref.title.last().isHighSurrogate())
    }

    private fun saved(extra: Int): Bundle {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity.get().savedStateRegistry.registerSavedStateProvider("extra") { Bundle().apply { putString("x", "a".repeat(extra)) } }
        return Bundle().also { activity.saveInstanceState(it) }
    }

    @Test fun `a state that would end the app is not saved`() = assertTrue(saved(600_000).isEmpty)

    @Test fun `a usual state is saved`() {
        val bundle = saved(10_000)
        assertNotNull(bundle.keySet().firstOrNull { "SavedStateRegistry" in it || "savedstate" in it.lowercase() })
    }
}
