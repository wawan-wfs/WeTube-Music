package com.wfsproject.wetubemusic.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.Session
import com.wfsproject.wetubemusic.core.YtApi

private const val START = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"

/** Google's own sign-in page. The app sees none of what's typed, only the session it ends in. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SignInScreen() {
    val app = App.app
    var loading by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        PageBar(stringResource(R.string.sign_in))
        Text(stringResource(R.string.sign_in_note), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        AndroidView({ context ->
            val cookies = CookieManager.getInstance()
            // A page left over from the last account would sign in as it.
            cookies.removeAllCookies(null)
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
                cookies.setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    private var done = false

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https"

                    override fun onPageFinished(view: WebView, url: String) {
                        loading = false
                        if (done || !url.startsWith(YtApi.ORIGIN)) return
                        val found = Session(cookies.getCookie(YtApi.ORIGIN).orEmpty())
                        if (!found.valid) return
                        done = true
                        view.evaluateJavascript("window.ytcfg&&ytcfg.get('VISITOR_DATA')||''") { v ->
                            app.api.signIn(found.copy(visitorData = v?.trim('"')?.replace("\\u003d", "=")?.takeIf { it.isNotEmpty() && it != "null" }))
                            Load.cache.evictAll()
                            // Google ends a session two places use: from here on it's the app's alone.
                            cookies.removeAllCookies(null)
                            app.nav.back()
                            say(R.string.signed_in)
                        }
                    }
                }
                loadUrl(START)
            }
        }, Modifier.fillMaxSize(), onRelease = { it.destroy() })
    }
}
