package com.arend.freedom.tools.webapp

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.Site
import com.arend.freedom.core.Sites
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen

class MainActivity : FreedomActivity() {

    private var sites by mutableStateOf<List<Site>>(emptyList())
    /** Site being edited: null = none, index -1 = new. */
    private var editing by mutableStateOf<Pair<Int, Site>?>(null)
    private var openUrl by mutableStateOf<String?>(null)
    private var pageUrl by mutableStateOf("")
    private var pageTitle by mutableStateOf("")
    private var loadProgress by mutableStateOf(1f)
    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sites = load()
        openUrl = savedInstanceState?.getString("url")
            ?: intent?.getStringExtra(FreedomContract.EXTRA_WEBAPP_URL)
        setFreedomContent { if (openUrl != null) Browser() else SiteList() }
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

    // ---- storage: shared Freedom folder, private preferences as fallback ----

    private fun load(): List<Site> = Sites.parse(
        FreedomStorage.readConfig(Sites.CONFIG_KEY)
            ?: getSharedPreferences("webapp", MODE_PRIVATE).getString("sites", null),
    )

    private fun store(list: List<Site>) {
        sites = list
        val json = Sites.serialize(list)
        getSharedPreferences("webapp", MODE_PRIVATE).edit().putString("sites", json).apply()
        FreedomStorage.writeConfig(Sites.CONFIG_KEY, json)
    }

    // ---------------- list ----------------

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun SiteList() {
        val c = LocalFreedomColors.current
        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
            ToolButton("+ " + stringResource(R.string.add)) { editing = -1 to Site("", "") }
            if (sites.isEmpty()) Text(stringResource(R.string.empty), color = c.textDim)
            sites.forEachIndexed { i, site ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(c.surface)
                        .combinedClickable(onClick = { openUrl = site.url }, onLongClick = { editing = i to site })
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteAvatar(site)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(site.name, color = c.text, fontSize = 16.sp)
                        Text(Sites.hostOf(site.url), color = c.textDim, fontSize = 12.sp, fontFamily = TerminalFont)
                    }
                    Text("✎", color = c.textDim, fontSize = 18.sp, modifier = Modifier.clickable { editing = i to site }.padding(8.dp))
                }
            }
        }
        EditDialog()
    }

    /** Avatar for a saved site: the custom icon when set, otherwise the first letter. */
    @Composable
    private fun SiteAvatar(site: Site) {
        val c = LocalFreedomColors.current
        val bitmap = remember(site.icon) {
            site.icon?.let { p -> runCatching { android.graphics.BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull() }
        }
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp).background(c.surface))
        } else {
            Text(
                site.name.take(1).uppercase(),
                color = c.background, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(c.accent).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }

    @Composable
    private fun EditDialog() {
        val c = LocalFreedomColors.current
        val (index, site) = editing ?: return
        var name by remember(editing) { mutableStateOf(site.name) }
        var url by remember(editing) { mutableStateOf(site.url) }
        var icon by remember(editing) { mutableStateOf(site.icon) }
        var error by remember(editing) { mutableStateOf(false) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                FreedomStorage.saveIcon(this, uri, name.ifBlank { "web" })?.let { icon = it }
            }
        }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(if (index < 0) R.string.add else R.string.edit)) },
            text = {
                Column {
                    ToolLabel(stringResource(R.string.name))
                    ToolField(name, { name = it }, "Site")
                    Spacer(Modifier.padding(4.dp))
                    ToolLabel(stringResource(R.string.url))
                    ToolField(url, { url = it; error = false }, "example.com")
                    if (error) Text(stringResource(R.string.invalid_url), color = c.accent, fontSize = 12.sp)
                    Spacer(Modifier.padding(4.dp))
                    ToolLabel(stringResource(R.string.icon))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SiteAvatar(Site(name.ifBlank { "?" }, url.ifBlank { "https://x" }, icon))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.choose_icon),
                            color = c.accent, fontSize = 14.sp,
                            modifier = Modifier.clickable { picker.launch("image/*") }.padding(6.dp),
                        )
                        if (icon != null) Text(
                            stringResource(R.string.remove_icon),
                            color = c.textDim, fontSize = 14.sp,
                            modifier = Modifier.clickable { icon = null }.padding(6.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val u = Sites.normalizeUrl(url)
                    if (u == null) { error = true; return@TextButton }
                    val s = Site(name.trim().ifEmpty { Sites.hostOf(u) }, u, icon)
                    store(if (index < 0) sites + s else sites.toMutableList().also { it[index] = s })
                    editing = null
                }) { Text(stringResource(R.string.save), color = c.accent) }
            },
            dismissButton = {
                Row {
                    if (index >= 0) TextButton(onClick = {
                        store(sites.filterIndexed { i, _ -> i != index })
                        editing = null
                    }) { Text(stringResource(R.string.delete), color = c.textDim) }
                    TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel), color = c.text) }
                }
            },
            containerColor = c.surface,
            titleContentColor = c.text,
        )
    }

    // ---------------- browser ----------------

    private fun closeBrowser() {
        webView?.apply { stopLoading(); loadUrl("about:blank") }
        openUrl = null
        pageUrl = ""
        pageTitle = ""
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

    @Composable
    private fun Browser() {
        val c = LocalFreedomColors.current
        val start = openUrl ?: return
        var address by remember(start) { mutableStateOf(start) }
        var lastPage by remember { mutableStateOf("") }
        if (pageUrl != lastPage) { lastPage = pageUrl; if (pageUrl.isNotEmpty()) address = pageUrl }

        BackHandler {
            val wv = webView
            if (wv != null && wv.canGoBack()) wv.goBack() else closeBrowser()
        }

        Column(Modifier.fillMaxSize().background(c.background).imePadding()) {
            Row(
                Modifier.fillMaxWidth().background(c.panel).padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarAction("✕") { closeBrowser() }
                BarAction("‹") { webView?.let { if (it.canGoBack()) it.goBack() } }
                ToolField(address, { address = it }, "https://", modifier = Modifier.weight(1f))
                BarAction("→") {
                    val u = Sites.normalizeUrl(address)
                    if (u != null) webView?.loadUrl(u)
                }
                BarAction("⟳") { webView?.reload() }
                BarAction("☆") { editing = -1 to Site(pageTitle.take(40), pageUrl.ifEmpty { start }) }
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
        EditDialog()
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
