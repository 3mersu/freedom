package com.arend.freedom.tools.hash

import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FreedomActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent {
            var text by remember { mutableStateOf("") }
            var expected by remember { mutableStateOf("") }
            var source by remember { mutableStateOf("") }
            var results by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
            val scope = rememberCoroutineScope()
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri != null) scope.launch {
                    results = withContext(Dispatchers.IO) {
                        runCatching { contentResolver.openInputStream(uri)!!.let(Hashes::ofStream) }.getOrDefault(emptyMap())
                    }
                    source = uri.lastPathSegment.orEmpty()
                }
            }
            ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
                ToolLabel(stringResource(R.string.text))
                ToolField(text, { text = it }, "hello", singleLine = false)
                ToolButtons {
                    ToolButton(stringResource(R.string.calc)) { results = Hashes.ofText(text); source = "" }
                    ToolButton(stringResource(R.string.pick_file), primary = false) { picker.launch(arrayOf("*/*")) }
                }
                ToolLabel(stringResource(R.string.compare))
                ToolField(expected, { expected = it }, "e3b0c442…")
                if (results.isNotEmpty()) {
                    val c = LocalFreedomColors.current
                    if (source.isNotEmpty()) Text(source, color = c.textDim)
                    ToolOutput(results.entries.joinToString("\n") { (k, v) -> "%-8s %s".format(k, v) })
                    if (expected.isNotBlank()) {
                        val m = Hashes.matching(results, expected)
                        Text(
                            if (m != null) "${stringResource(R.string.match)} ($m)" else stringResource(R.string.no_match),
                            color = c.accent,
                        )
                    }
                    Text(stringResource(R.string.copy_hint), color = c.textDim)
                }
            }
        }
    }
}
