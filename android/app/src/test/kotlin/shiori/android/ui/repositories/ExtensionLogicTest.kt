package shiori.android.ui.repositories

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import shiori.android.ui.manyExtensions
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExtensionLogicTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `addresses are checked`() {
        fun good(text: String) = assertIs<RepositoryAddress.Good>(checkRepositoryAddress(text), text).url
        assertEquals("https://repo.example/index.min.json", good("  https://repo.example/index.min.json\n"))
        assertEquals("https://repo.example/i.json", good("repo.example/i.json"))
        for (bad in listOf("", "http://repo.example/a", "https://user:pass@repo.example/", "file:///etc/passwd", "javascript:alert(1)", "https://", "not an address", "localhost")) {
            assertIs<RepositoryAddress.Bad>(checkRepositoryAddress(bad), bad)
        }
    }

    @Test fun `updates come first, then installed, then the rest`() {
        val rows = extensionRows(manyExtensions(20), "", null)
        assertEquals(listOf("Updates (1)", "Installed (2)", "Available (17)"), rows.filterIsInstance<ExtensionRow.Header>().map { it.title })
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
        assertEquals(listOf("demo.many.x19"), extensionRows(manyExtensions(20), "0019", null).filterIsInstance<ExtensionRow.Item>().map { it.key })
    }

    @Test fun `languages have names`() {
        assertEquals("English", languageName("en"))
        assertEquals("All languages", languageName("all"))
        assertEquals("PT-BR", languageCode("pt-BR"))
    }

    @Test fun `icons come over https only and a broken one is no icon`() = runTest {
        val asked = mutableListOf<String>()
        val loader = IconLoader(folder.root) { asked += it; byteArrayOf(1, 2, 3) }
        assertNull(loader.load("http://repo.example/a.png"))
        assertNull(loader.load(null))
        assertEquals(emptyList(), asked)
        assertNull(loader.load("https://repo.example/a.png"))
        assertEquals(1, asked.size)
        assertEquals(emptyList(), folder.root.list()!!.toList())
    }
}
