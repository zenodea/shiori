package shiori.sourceapi

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.network.interceptor.CloudflareChallengeException
import eu.kanade.tachiyomi.util.system.setDefaultSettings
import eu.kanade.tachiyomi.util.system.setUserAgent
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import shiori.android.sourceapi.R

/**
 * Shows a Cloudflare challenge the hidden WebView could not pass, so the user can. Finishes with RESULT_OK once the
 * site has set a new clearance cookie; the caller then retries. Cookies are shared with the extensions' client.
 */
class ChallengeActivity : Activity() {

    private var webView: WebView? = null
    private val cookies = AndroidCookieJar()
    private lateinit var url: HttpUrl
    private var oldClearance: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = intent.getStringExtra(EXTRA_URL)?.toHttpUrlOrNull()
        if (target == null) {
            finish()
            return
        }
        url = target
        oldClearance = clearance()

        val title = TextView(this).apply {
            textSize = 16f
            setPadding(dp(16), dp(8), dp(8), dp(8))
        }
        val close = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.challenge_close)
            minHeight = dp(48)
            setOnClickListener { finish() }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        val view = try {
            createWebView { host -> title.text = getString(R.string.challenge_title, host) }
        } catch (_: Exception) { // No WebView on this device, or it is being updated.
            finish()
            return
        }
        webView = view
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v: View, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
        view.loadUrl(url.toString())
    }

    /** [showHost] gets the host of every page that opens: a page may lead to any other site. */
    private fun createWebView(showHost: (String) -> Unit) = WebView(this).apply {
        showHost(this@ChallengeActivity.url.host)
        setDefaultSettings()
        settings.setSupportMultipleWindows(false)
        intent.getStringExtra(EXTRA_USER_AGENT)?.let { setUserAgent(it) }
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, pageUrl: String, favicon: Bitmap?) =
                showHost(pageUrl.toHttpUrlOrNull()?.host ?: pageUrl.substringBefore(':'))

            override fun onPageFinished(view: WebView, pageUrl: String) = finishIfCleared()

            // The challenge page only needs web addresses; never hand anything else to other apps.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme != "https" && request.url.scheme != "http"

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                finish()
                return true
            }
        }
    }

    private fun clearance() = cookies.get(url).firstOrNull { it.name == "cf_clearance" }?.value

    private fun finishIfCleared() {
        val now = clearance()
        if (!now.isNullOrBlank() && now != oldClearance) {
            setResult(RESULT_OK)
            finish()
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_USER_AGENT = "userAgent"

        fun intent(context: Context, challenge: CloudflareChallengeException): Intent =
            intent(context, challenge.url, challenge.userAgent)

        fun intent(context: Context, url: String, userAgent: String): Intent =
            Intent(context, ChallengeActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_USER_AGENT, userAgent)
    }
}
