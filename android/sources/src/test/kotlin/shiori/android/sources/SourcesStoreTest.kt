package shiori.android.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SourcesStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val file get() = File(folder.root, "deep/sources.json")

    @Test
    fun `state survives a restart`() {
        SourcesStore(file).update { it.copy(repositories = listOf(RepositoryRecord("https://a.example", "A"))) }
        assertEquals("A", SourcesStore(file).state.value.repositories.single().name)
        assertFalse(File(file.path + ".tmp").exists())
    }

    @Test
    fun `an unreadable file trusts nothing`() {
        file.parentFile!!.mkdirs()
        file.writeText("{\"trust\":[{\"finger")
        val store = SourcesStore(file)
        assertTrue(store.isFresh)
        assertTrue(store.state.value.trust.isEmpty())
        assertTrue(File(file.path + ".unreadable").isFile) // set aside, not thrown away
    }

    @Test
    fun `an extension that died twice while starting is left alone until cleared`() {
        val attempts = LoadAttempts(folder.newFolder())
        assertFalse(attempts.isBlocked("a"))
        attempts.begin("a")
        assertFalse(attempts.isBlocked("a"))
        attempts.begin("a")
        assertTrue(attempts.isBlocked("a"))
        assertFalse(attempts.isBlocked("b"))
        attempts.clear("a")
        assertFalse(attempts.isBlocked("a"))
    }

    @Test
    fun `an attempt that cannot be written down does not keep an extension from starting`() {
        val attempts = LoadAttempts(folder.newFile())
        attempts.begin("a")
        assertFalse(attempts.isBlocked("a"))
    }
}
