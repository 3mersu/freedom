package com.arend.freedom.tools.find

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.FreedomStorage
import com.arend.freedom.core.Search
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val EDITOR_PKG = FreedomContract.PKG_EDITOR
private const val FILES_PKG = FreedomContract.PKG_FILES
private const val DISPLAY_CAP = 300

private val textExtensions = setOf(
    "txt", "md", "log", "csv", "json", "xml", "html", "htm", "css", "js", "kt", "java", "py", "sh",
    "c", "h", "cpp", "yml", "yaml", "ini", "conf", "cfg", "properties", "toml", "sql", "lst", "env",
    "gradle", "kts", "rb", "go", "rs", "php", "ts", "tsx", "jsx", "bat", "ps1", "srt", "vtt",
)

private fun isText(f: File): Boolean =
    f.extension.lowercase() in textExtensions || (f.extension.isEmpty() && f.length() < 256 * 1024)

class MainActivity : FreedomActivity() {

    private var query by mutableStateOf("")
    private var mode by mutableStateOf(Search.Mode.BOTH)
    private var ignoreCase by mutableStateOf(true)
    private var regex by mutableStateOf(false)
    private var exts by mutableStateOf("")
    private var dir by mutableStateOf(FreedomStorage.home)
    private var hasAccess by mutableStateOf(false)
    private var running by mutableStateOf(false)
    private var done by mutableStateOf(false)
    private var message by mutableStateOf("")
    private val results = mutableStateListOf<Search.Hit>()

    @Volatile private var stopFlag = false

    private val storageRoot: File get() = Environment.getExternalStorageDirectory()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dir = intent?.getStringExtra(FreedomContract.EXTRA_FIND_PATH)?.let(::File)?.takeIf { it.isDirectory }
            ?: FreedomStorage.home.takeIf { it.isDirectory } ?: storageRoot
        setFreedomContent { Screen() }
    }

    override fun onResume() {
        super.onResume()
        hasAccess = FreedomStorage.hasAccess()
        FreedomStorage.ensureLayout()
    }

    private fun start() {
        if (running) return
        results.clear()
        message = ""
        done = false
        val options = Search.Options(
            query = query.trim(),
            mode = mode,
            ignoreCase = ignoreCase,
            regex = regex,
            extensions = exts.split(',', ' ', '.').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet(),
            maxResults = 1000,
        )
        val root = dir
        stopFlag = false
        running = true
        MainScope().launch {
            val collected = ArrayList<Search.Hit>()
            val error = withContext(Dispatchers.IO) {
                runCatching {
                    Search.run(root, options, ::isText, stop = { stopFlag }) { hit ->
                        collected.add(hit)
                    }
                }.exceptionOrNull()
            }
            when (error) {
                null -> { results.addAll(collected.take(DISPLAY_CAP)); done = true }
                is Search.BadQuery -> message = getString(R.string.bad_query)
                else -> message = getString(R.string.error, error.message ?: "")
            }
            if (collected.size > DISPLAY_CAP) message = getString(R.string.capped, DISPLAY_CAP, collected.size)
            running = false
        }
    }

    private fun stop() { stopFlag = true }

    private fun open(hit: Search.Hit) {
        val f = File(hit.path)
        val intent = when {
            hit.isDir -> Intent().setClassName(FILES_PKG, "$FILES_PKG.MainActivity")
                .putExtra(FreedomContract.EXTRA_FILES_PATH, f.path)
            isText(f) -> Intent().setClassName(EDITOR_PKG, "$EDITOR_PKG.MainActivity")
                .putExtra(FreedomContract.EXTRA_EDITOR_PATH, f.path)
            else -> Intent().setClassName(FILES_PKG, "$FILES_PKG.MainActivity")
                .putExtra(FreedomContract.EXTRA_FILES_PATH, (f.parentFile ?: f).path)
        }
        runCatching { startActivity(intent) }.onFailure { message = getString(R.string.no_app) }
    }

    @Composable
    private fun Screen() {
        val c = LocalFreedomColors.current
        ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
            if (!hasAccess) {
                Text(stringResource(R.string.no_access), color = c.text)
                ToolButton(stringResource(R.string.allow)) { FreedomStorage.requestAccess(this@MainActivity) }
                return@ToolScreen
            }

            ToolField(query, { query = it }, stringResource(R.string.query_hint))

            // The single filter: what the query is matched against.
            ToolLabel(stringResource(R.string.match))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.mode_both), mode == Search.Mode.BOTH) { mode = Search.Mode.BOTH }
                Chip(stringResource(R.string.mode_content), mode == Search.Mode.CONTENT) { mode = Search.Mode.CONTENT }
                Chip(stringResource(R.string.mode_name), mode == Search.Mode.NAME) { mode = Search.Mode.NAME }
            }

            // Target folder.
            ToolLabel(stringResource(R.string.folder))
            Text(
                dir.path.replaceFirst(storageRoot.path, "~sd"),
                color = c.textDim, fontFamily = TerminalFont, fontSize = 12.sp, maxLines = 1,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Link(stringResource(R.string.home)) { dir = FreedomStorage.home }
                Link(stringResource(R.string.storage)) { dir = storageRoot }
                Link(stringResource(R.string.downloads)) {
                    dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                }
            }

            ToolCheck(stringResource(R.string.ignore_case), ignoreCase) { ignoreCase = it }
            ToolCheck(stringResource(R.string.regex), regex) { regex = it }
            if (mode != Search.Mode.NAME) ToolField(exts, { exts = it }, stringResource(R.string.exts_hint))

            ToolButtons {
                ToolButton(stringResource(if (running) R.string.searching else R.string.search), enabled = !running) { start() }
                if (running) ToolButton(stringResource(R.string.stop), primary = false) { stop() }
            }

            if (message.isNotEmpty()) Text(message, color = c.accent, fontSize = 12.sp)

            if (results.isNotEmpty() || done) {
                Spacer(Modifier.height(4.dp))
                ToolLabel(stringResource(R.string.results, results.size))
            }
            if (done && results.isEmpty() && message.isEmpty()) Text(stringResource(R.string.none), color = c.textDim)
            results.forEach { Result(it) }
        }
    }

    @Composable
    private fun Result(hit: Search.Hit) {
        val c = LocalFreedomColors.current
        Column(
            Modifier.fillMaxWidth().clickable { open(hit) }.padding(vertical = 6.dp),
        ) {
            val head = buildString {
                append(if (hit.isDir) "▣ " else "▤ ")
                append(hit.name)
                if (hit.matches > 0) append("   ").append(stringResource(R.string.line_count, hit.line, hit.matches))
            }
            Text(head, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                hit.path.replaceFirst(storageRoot.path, "~sd"),
                color = c.textDim, fontSize = 11.sp, fontFamily = TerminalFont, maxLines = 1,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            )
            if (hit.matches > 0 && hit.snippet != hit.name) {
                Text(hit.snippet, color = c.accent, fontSize = 12.sp, fontFamily = TerminalFont, maxLines = 2)
            }
        }
    }

    @Composable
    private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
        val c = LocalFreedomColors.current
        Text(
            label,
            color = if (selected) c.background else c.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .background(if (selected) c.accent else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(4.dp))
                .border(1.dp, c.accent, RoundedCornerShape(4.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }

    @Composable
    private fun Link(label: String, onClick: () -> Unit) {
        Text(label, color = LocalFreedomColors.current.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onClick).padding(vertical = 4.dp))
    }
}
