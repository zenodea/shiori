package shiori.android.sources.live

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Needs the network and runs third-party code, so only when asked:
 * -e live true -e repository <index address> -e extension <package> [-e language en] [-e query text]
 */
@RunWith(AndroidJUnit4::class)
class LiveExtensionTest {
    /** Run on its own, after the other test: -e restart true */
    @Test
    fun idsWorkAfterRestart() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("restart") == "true")
        LiveFlow.runAfterRestart(InstrumentationRegistry.getInstrumentation().targetContext) { Log.i("SourcesLive", it) }
    }

    /** Run on its own, after the others: -e damaged true -e extension ... */
    @Test
    fun damagedStateLosesNoExtension() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("damaged") == "true")
        LiveFlow.runWithDamagedState(
            InstrumentationRegistry.getInstrumentation().targetContext,
            arguments.getString("extension")!!,
        ) { Log.i("SourcesLive", it) }
    }

    @Test
    fun realExtensionFromRepositoryToPageImage() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("live") == "true")
        val repository = arguments.getString("repository")
        val extension = arguments.getString("extension")
        assumeNotNull(repository, extension)
        LiveFlow.run(
            InstrumentationRegistry.getInstrumentation().targetContext,
            repository!!,
            extension!!,
            arguments.getString("language") ?: "en",
            arguments.getString("query") ?: "one",
        ) { Log.i("SourcesLive", it) }
    }
}
