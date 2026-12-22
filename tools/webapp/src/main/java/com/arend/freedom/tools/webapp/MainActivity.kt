package com.arend.freedom.tools.webapp

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.Sites
import com.arend.freedom.core.WebAppStore
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolField

/**
 * The WebApp browser. Opened by the launcher for one saved web app (its URL comes in an
 * intent extra). Web apps are created and edited from the launcher's "Web apps +" entry.
 */
class MainActivity : FreedomActivity() {

    private var openUrl by mutableStateOf<String?>(null)
    private var pageUrl by mutableStateOf("")
    private var pageTitle by mutableStateOf("")
    private var loadProgress by mutableStateOf(1f)
    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openUrl = savedInstanceState?.getString("url")
            ?: intent?.getStringExtra(FreedomContract.EXTRA_WEBAPP_URL)
        if (openUrl == null) { finish(); return }
        setFreedomContent { Browser() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        openUrl?.let { outState.putString("url", webView?.url ?: it) }
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(start: String) = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return when (uri.scheme?.lowercase()) {
                    "http", "https" -> false
                    // Phone numbers, e-mail and maps go to the matching Android app; anything else is ignored.
                    "tel", "mailto", "geo" -> { runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }; true }
                    else -> true
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                pageUrl = url
                loadProgress = 0.1f
            }

            override fun onPageFinished(view: WebView, url: String) {
                pageUrl = url
                pageTitle = view.title.orEmpty()
                loadProgress = 1f
            }
        }
        webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) { loadProgress = newProgress / 100f }
            override fun onReceivedTitle(view: WebView, title: String?) { pageTitle = title.orEmpty() }
        }
        loadUrl(start)
    }

    /** Saves the current page as a new web app in the shared Freedom folder. */
    private fun bookmark(start: String) {
        val saved = WebAppStore.save(this, pageTitle.take(40), pageUrl.ifEmpty { start }, null)
        val msg = if (saved != null) R.string.saved else R.string.save_failed
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    @Composable
    private fun Browser() {
        val c = LocalFreedomColors.current
        val start = openUrl ?: return
        var address by remember(start) { mutableStateOf(start) }
        var lastPage by remember { mutableStateOf("") }
        if (pageUrl != lastPage) { lastPage = pageUrl; if (pageUrl.isNotEmpty()) address = pageUrl }

        BackHandler {
            val wv = webView
            if (wv != null && wv.canGoBack()) wv.goBack() else finish()
        }

        Column(Modifier.fillMaxSize().background(c.background).imePadding()) {
            Row(
                Modifier.fillMaxWidth().background(c.panel).padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarAction("✕") { finish() }
                BarAction("‹") { webView?.let { if (it.canGoBack()) it.goBack() } }
                ToolField(address, { address = it }, "https://", modifier = Modifier.weight(1f))
                BarAction("→") {
                    val u = Sites.normalizeUrl(address)
                    if (u != null) webView?.loadUrl(u)
                }
                BarAction("⟳") { webView?.reload() }
                BarAction("☆") { bookmark(start) }
            }
            if (loadProgress < 1f) {
                LinearProgressIndicator(progress = { loadProgress }, modifier = Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
            }
            AndroidView(
                factory = { webView ?: createWebView(start).also { webView = it } },
                update = { wv -> if (wv.url == null || wv.url == "about:blank") wv.loadUrl(start) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    @Composable
    private fun BarAction(label: String, onClick: () -> Unit) {
        Text(
            label,
            color = LocalFreedomColors.current.accent,
            fontSize = 20.sp,
            modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
