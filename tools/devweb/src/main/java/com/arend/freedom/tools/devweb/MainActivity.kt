package com.arend.freedom.tools.devweb

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.copyToClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val EDITOR_PKG = FreedomContract.PKG_EDITOR
private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0 Safari/537.36"
private const val HOME_URL = "https://duckduckgo.com"
private const val MAX_TRAFFIC = 600
private const val MAX_CONSOLE = 500

private enum class Panel { NONE, CONSOLE, TRAFFIC, SOURCE }
private data class ConsoleLine(val text: String, val level: String)
private data class Req(val method: String, val url: String, val type: String)

class MainActivity : FreedomActivity() {

    private var webView: WebView? = null
    private val main = Handler(Looper.getMainLooper())

    private var address by mutableStateOf(HOME_URL)
    private var currentUrl by mutableStateOf("")
    private var loadProgress by mutableStateOf(0)
    private var panel by mutableStateOf(Panel.NONE)
    private var desktop by mutableStateOf(false)
    private var evalInput by mutableStateOf("")
    private var source by mutableStateOf("")
    private var message by mutableStateOf("")
    private val console = mutableStateListOf<ConsoleLine>()
    private val traffic = mutableStateListOf<Req>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent { Screen() }
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(): WebView = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.mediaPlaybackRequiresUserGesture = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        val self = this@MainActivity
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                self.main.post { self.loadProgress = newProgress }
            }
            override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
                val where = cm.sourceId()?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                val line = buildString {
                    append(cm.message())
                    if (where != null) append("  (").append(where).append(':').append(cm.lineNumber()).append(')')
                }
                self.main.post { self.addConsole(ConsoleLine(line, cm.messageLevel().name.lowercase())) }
                return true
            }
        }

        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                self.main.post { self.currentUrl = url ?: ""; self.address = url ?: self.address; self.traffic.clear() }
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                self.main.post { self.loadProgress = 0; self.currentUrl = url ?: "" }
            }
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                request?.let {
                    val url = it.url.toString()
                    val type = WebTools.shortType(it.requestHeaders?.get("Accept"), url)
                    self.main.post { self.addTraffic(Req(it.method, url, type)) }
                }
                return null
            }
        }

        setDownloadListener { url, _, _, mime, _ -> download(url, mime) }

        setOnLongClickListener {
            val result = (it as WebView).hitTestResult
            val extra = result.extra
            when (result.type) {
                WebView.HitTestResult.IMAGE_TYPE,
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                    if (extra != null && extra.startsWith("http")) { download(extra, null); true } else false
                }
                else -> false
            }
        }
    }

    private fun addConsole(line: ConsoleLine) {
        console.add(line)
        while (console.size > MAX_CONSOLE) console.removeAt(0)
    }

    private fun addTraffic(req: Req) {
        traffic.add(req)
        while (traffic.size > MAX_TRAFFIC) traffic.removeAt(0)
    }

    private fun load(input: String) {
        val url = WebTools.normalizeInput(input)
        if (url.isNotEmpty()) { message = ""; webView?.loadUrl(url) }
    }

    private fun applyUserAgent() {
        webView?.settings?.userAgentString = if (desktop) DESKTOP_UA else null
        webView?.reload()
    }

    private fun runEval() {
        val js = evalInput.trim()
        if (js.isEmpty()) return
        addConsole(ConsoleLine("> $js", "input"))
        webView?.evaluateJavascript(js) { result -> addConsole(ConsoleLine(unescapeJs(result), "result")) }
        evalInput = ""
    }

    /** Fills the source panel with the live DOM; [raw] re-downloads the original HTML instead. */
    private fun showSource(raw: Boolean) {
        panel = Panel.SOURCE
        if (!raw) {
            webView?.evaluateJavascript("(function(){return document.documentElement.outerHTML})()") {
                source = unescapeJs(it)
            }
            return
        }
        val url = currentUrl.ifEmpty { return }
        source = ""
        MainScope().launch {
            source = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", webView?.settings?.userAgentString ?: DESKTOP_UA)
                        CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
                    }
                    try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
                }.getOrElse { getString(R.string.fetch_failed, it.message ?: "") }
            }
        }
    }

    private fun saveSource() {
        if (source.isBlank()) return
        val name = WebTools.sanitize(WebTools.hostOf(currentUrl).ifBlank { "page" }) + ".html"
        runCatching {
            FreedomStorage.ensureLayout()
            val f = File(FreedomStorage.home, name)
            f.writeText(source)
            message = getString(R.string.saved, f.path)
            runCatching {
                startActivity(
                    android.content.Intent().setClassName(EDITOR_PKG, "$EDITOR_PKG.MainActivity")
                        .putExtra(FreedomContract.EXTRA_EDITOR_PATH, f.path),
                )
            }
        }.onFailure { message = getString(R.string.save_failed, it.message ?: "") }
    }

    private fun download(url: String, mime: String?) {
        if (!url.startsWith("http")) { message = getString(R.string.cant_download); return }
        message = getString(R.string.downloading, WebTools.hostOf(url))
        MainScope().launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", webView?.settings?.userAgentString ?: DESKTOP_UA)
                        CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
                    }
                    val type = mime ?: conn.contentType
                    var target = File(dir, WebTools.fileNameFor(url, type))
                    var i = 1
                    val base = target.nameWithoutExtension; val ext = target.extension
                    while (target.exists()) target = File(dir, base + " (" + i++ + ")" + if (ext.isEmpty()) "" else ".$ext")
                    try { conn.inputStream.use { inp -> target.outputStream().use { inp.copyTo(it) } } } finally { conn.disconnect() }
                    target.name
                }
            }
            message = result.fold({ getString(R.string.downloaded, it) }, { getString(R.string.download_failed, it.message ?: "") })
        }
    }

    // ---------------- UI ----------------

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        val context = LocalContext.current
        BackHandler(enabled = panel != Panel.NONE || webView?.canGoBack() == true) {
            if (panel != Panel.NONE) panel = Panel.NONE else webView?.goBack()
        }
        Column(Modifier.fillMaxSize().background(c.background)) {
            // Address bar
            Row(
                Modifier.fillMaxWidth().background(c.panel).padding(8.dp, 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Mono("‹", enabled = webView?.canGoBack() == true) { webView?.goBack() }
                Box(Modifier.weight(1f)) {
                    ToolField(address, { address = it }, "https://…", singleLine = true, imeAction = ImeAction.Go, onImeAction = { load(address) })
                }
                Mono(if (loadProgress in 1..99) "✕" else "⟳") { if (loadProgress in 1..99) webView?.stopLoading() else webView?.reload() }
            }
            if (loadProgress in 1..99) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(c.surface)) {
                    Box(Modifier.fillMaxWidth(loadProgress / 100f).height(2.dp).background(c.accent))
                }
            }
            // Dev toolbar
            Row(
                Modifier.fillMaxWidth().background(c.panel).horizontalScroll(rememberScrollState()).padding(8.dp, 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Tab(stringResource(R.string.console), panel == Panel.CONSOLE) { panel = toggle(Panel.CONSOLE) }
                Tab(stringResource(R.string.traffic_n, traffic.size), panel == Panel.TRAFFIC) { panel = toggle(Panel.TRAFFIC) }
                Tab(stringResource(R.string.source), panel == Panel.SOURCE) { showSource(false) }
                Mono2(stringResource(R.string.source_raw)) { showSource(true) }
                Mono2(stringResource(R.string.ua_desktop) + if (desktop) " ✓" else "") { desktop = !desktop; applyUserAgent() }
                Mono2(stringResource(R.string.clear)) { clearData() }
            }
            if (message.isNotEmpty()) Text(message, color = c.accent, fontSize = 11.sp, modifier = Modifier.padding(8.dp, 2.dp))

            // WebView + panel overlay
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { webView ?: buildWebView().also { webView = it; it.loadUrl(HOME_URL) } },
                    modifier = Modifier.fillMaxSize(),
                )
                if (panel != Panel.NONE) {
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.55f)
                            .background(c.background).border(1.dp, c.surface),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().background(c.panel).padding(10.dp, 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(panelTitle(), color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            if (panel == Panel.CONSOLE) Mono2(stringResource(R.string.clear)) { console.clear() }
                            if (panel == Panel.SOURCE) Mono2(stringResource(R.string.save)) { saveSource() }
                            if (panel == Panel.SOURCE && source.isNotEmpty()) Mono2(stringResource(R.string.copy)) { copyToClipboard(context, source) }
                            Spacer(Modifier.width(8.dp))
                            Mono("✕") { panel = Panel.NONE }
                        }
                        when (panel) {
                            Panel.CONSOLE -> ConsolePanel()
                            Panel.TRAFFIC -> TrafficPanel()
                            Panel.SOURCE -> SourcePanel()
                            Panel.NONE -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun toggle(p: Panel) = if (panel == p) Panel.NONE else p

    @Composable
    private fun ColumnScope.ConsolePanel() {
        val c = LocalFreedomColors.current
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(8.dp)) {
            items(console) { l ->
                val color = when (l.level) {
                    "error" -> Color(0xFFFF6B6B); "warning" -> Color(0xFFFFC857)
                    "input" -> c.accent; "result" -> c.textDim; else -> c.text
                }
                Text(l.text, color = color, fontFamily = TerminalFont, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) {
                ToolField(evalInput, { evalInput = it }, "console: JS…", singleLine = true, imeAction = ImeAction.Go, onImeAction = { runEval() })
            }
            ToolButton(stringResource(R.string.run)) { runEval() }
        }
    }

    @Composable
    private fun ColumnScope.TrafficPanel() {
        val c = LocalFreedomColors.current
        val context = LocalContext.current
        if (traffic.isEmpty()) { Text(stringResource(R.string.traffic_empty), color = c.textDim, modifier = Modifier.padding(10.dp)); return }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(8.dp)) {
            items(traffic.reversed()) { r ->
                Row(Modifier.fillMaxWidth().clickable { copyToClipboard(context, r.url) }.padding(vertical = 3.dp)) {
                    Text(r.type.padEnd(5).take(5), color = c.accent, fontFamily = TerminalFont, fontSize = 11.sp)
                    Spacer(Modifier.width(6.dp))
                    Text(r.url, color = c.textDim, fontFamily = TerminalFont, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }

    @Composable
    private fun ColumnScope.SourcePanel() {
        val c = LocalFreedomColors.current
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(8.dp)) {
            item {
                Text(
                    source.ifEmpty { stringResource(R.string.loading) },
                    color = c.text, fontFamily = TerminalFont, fontSize = 11.sp,
                )
            }
        }
    }

    private fun clearData() {
        webView?.clearCache(true)
        CookieManager.getInstance().removeAllCookies(null)
        webView?.clearHistory()
        message = getString(R.string.cleared)
    }

    private fun panelTitle(): String = when (panel) {
        Panel.CONSOLE -> getString(R.string.console)
        Panel.TRAFFIC -> getString(R.string.traffic)
        Panel.SOURCE -> getString(R.string.source)
        Panel.NONE -> ""
    }

    @Composable private fun stringResource(id: Int) = androidx.compose.ui.res.stringResource(id)
    @Composable private fun stringResource(id: Int, arg: Any) = androidx.compose.ui.res.stringResource(id, arg)

    @Composable
    private fun Tab(label: String, active: Boolean, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        Text(
            label, color = if (active) c.background else c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.background(if (active) c.accent else Color.Transparent, RoundedCornerShape(4.dp))
                .border(1.dp, c.accent, RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(10.dp, 6.dp),
        )
    }

    @Composable
    private fun Mono2(label: String, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        Text(label, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.border(1.dp, c.textDim, RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(10.dp, 6.dp))
    }

    @Composable
    private fun Mono(glyph: String, enabled: Boolean = true, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        Text(glyph, color = if (enabled) c.accent else c.textDim, fontSize = 18.sp, fontFamily = TerminalFont, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(enabled = enabled, onClick = onClick).padding(8.dp, 4.dp))
    }
}

/** Turns the JSON string that evaluateJavascript returns back into plain text. */
private fun unescapeJs(s: String?): String {
    if (s == null) return ""
    var t = s
    if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) t = t.substring(1, t.length - 1)
    return t.replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"")
        .replace("\\u003C", "<").replace("\\u003E", ">").replace("\\u0026", "&").replace("\\/", "/").replace("\\\\", "\\")
}
