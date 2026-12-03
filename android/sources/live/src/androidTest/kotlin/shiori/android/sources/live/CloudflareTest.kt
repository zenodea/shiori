package shiori.android.sources.live

import android.app.Activity
import android.content.Intent
import android.webkit.CookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.interceptor.CloudflareChallengeException
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import shiori.sourceapi.ChallengeActivity
import shiori.sourceapi.SourceApi
import java.util.concurrent.CopyOnWriteArrayList

/** A made-up site on this device that answers like Cloudflare until a clearance cookie is sent. No network needed. */
@RunWith(AndroidJUnit4::class)
class CloudflareTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = MockWebServer()
    private lateinit var network: NetworkHelper

    @Volatile
    private var challengePage = ""
    private val userAgents = CopyOnWriteArrayList<String>()

    private val solves = """<script>setTimeout(() => { document.cookie = "cf_clearance=passed; path=/"; location.reload() }, 500)</script>"""
    private val needsTheUser =
        """<script>setInterval(() => postMessage({source: "cloudflare-challenge", event: "interactiveBegin"}, "*"), 200)</script>"""

    @Before
    fun setUp() {
        network = SourceApi.init(instrumentation.targetContext)
        instrumentation.runOnMainSync { CookieManager.getInstance().removeAllCookies(null) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                userAgents += request.headers["User-Agent"].orEmpty()
                val passed = request.headers["Cookie"].orEmpty().contains("cf_clearance=passed")
                val answer = MockResponse.Builder().addHeader("Server", "cloudflare").addHeader("Content-Type", "text/html")
                return if (passed) {
                    answer.body("<p>the page</p>").build()
                } else {
                    answer.code(403).addHeader("cf-mitigated", "challenge").body(challengePage).build()
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.close()

    private fun get() = network.client.newCall(GET(server.url("/page").toString())).execute()

    @Test
    fun aChallengeThatSolvesItselfIsInvisible() {
        challengePage = solves
        get().use {
            assertEquals(200, it.code)
            assertEquals("<p>the page</p>", it.body.string())
        }
        assertEquals("the browser and the client must look the same", 1, userAgents.toSet().size)
    }

    @Test
    fun aChallengeThatNeedsTheUserIsOfferedVisiblyAndThenRetried() {
        challengePage = needsTheUser
        val challenge = try {
            get().close()
            fail("passed without clearance")
            return
        } catch (e: CloudflareChallengeException) {
            e
        }
        assertEquals(server.url("/page").toString(), challenge.url)

        challengePage = solves // the user solves it
        val intent = ChallengeActivity.intent(instrumentation.targetContext, challenge)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity: Activity = instrumentation.startActivitySync(intent)
        val end = System.currentTimeMillis() + 20_000
        while (!activity.isFinishing && System.currentTimeMillis() < end) Thread.sleep(100)
        assertTrue("the screen did not close", activity.isFinishing)
        get().use { assertEquals(200, it.code) }
        assertEquals(1, userAgents.toSet().size)
    }
}
