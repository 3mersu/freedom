package com.arend.freedom.tools.webaudit

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen
import com.arend.freedom.core.ui.copyToClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FreedomActivity() {

    private fun title(id: String): Int = when (id) {
        "https" -> R.string.t_https
        "http_redirect" -> R.string.t_http_redirect
        "tls_version" -> R.string.t_tls_version
        "cert_expiry" -> R.string.t_cert_expiry
        "cert_key" -> R.string.t_cert_key
        "cipher" -> R.string.t_cipher
        "cert_info" -> R.string.t_cert_info
        "hsts" -> R.string.t_hsts
        "csp" -> R.string.t_csp
        "csp_weak" -> R.string.t_csp_weak
        "clickjacking" -> R.string.t_clickjacking
        "nosniff" -> R.string.t_nosniff
        "referrer" -> R.string.t_referrer
        "permissions" -> R.string.t_permissions
        "cors" -> R.string.t_cors
        "cors_open" -> R.string.t_cors_open
        "server_version" -> R.string.t_server_version
        "powered_by" -> R.string.t_powered_by
        "cookie" -> R.string.t_cookie
        "cookie_flags" -> R.string.t_cookie_flags
        "tech" -> R.string.t_tech
        "http_status" -> R.string.t_http_status
        else -> R.string.t_redirects
    }

    private fun fix(id: String): Int? = when (id) {
        "https" -> R.string.f_https
        "http_redirect" -> R.string.f_http_redirect
        "tls_version" -> R.string.f_tls_version
        "cert_expiry" -> R.string.f_cert_expiry
        "cert_key" -> R.string.f_cert_key
        "cipher" -> R.string.f_cipher
        "hsts" -> R.string.f_hsts
        "csp", "csp_weak" -> R.string.f_csp
        "clickjacking" -> R.string.f_clickjacking
        "nosniff" -> R.string.f_nosniff
        "referrer" -> R.string.f_referrer
        "cors" -> R.string.f_cors
        "server_version", "powered_by" -> R.string.f_versions
        "cookie_flags" -> R.string.f_cookie_flags
        "http_status" -> R.string.f_http_status
        else -> null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFreedomContent {
            val c = LocalFreedomColors.current
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var url by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf("") }
            var checks by remember { mutableStateOf<List<Check>>(emptyList()) }
            var target by remember { mutableStateOf("") }
            var grade by remember { mutableStateOf("") }

            ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
                ToolLabel(stringResource(R.string.site))
                ToolField(url, { url = it.trim() }, "example.org")
                ToolButtons {
                    ToolButton(stringResource(if (busy) R.string.checking else R.string.check), enabled = !busy && url.isNotBlank()) {
                        busy = true; error = ""; checks = emptyList()
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { runCatching { Fetcher.observe(url) } }
                            busy = false
                            r.onSuccess { o ->
                                target = o.finalUrl
                                checks = Analyzer.analyze(o)
                                grade = Analyzer.grade(checks)
                            }.onFailure { error = getString(R.string.error, it.message ?: it.javaClass.simpleName) }
                        }
                    }
                    if (checks.isNotEmpty()) ToolButton(stringResource(R.string.copy_report), primary = false) {
                        copyToClipboard(context, buildString {
                            appendLine("Freedom Web Audit — $target — $grade")
                            checks.forEach { ch ->
                                appendLine("[${ch.status}] ${getString(title(ch.id))}${if (ch.value.isNotEmpty()) ": " + ch.value else ""}")
                                if (ch.status == Status.FAIL || ch.status == Status.WARN) fix(ch.id)?.let { appendLine("    → " + getString(it)) }
                            }
                        })
                    }
                }
                Text(stringResource(R.string.passive_note), color = c.textDim, fontSize = 12.sp)
                if (error.isNotEmpty()) Text(error, color = c.accent)

                if (checks.isNotEmpty()) {
                    val gradeColor = when (grade.first()) {
                        'A' -> Color(0xFF3DDC84)
                        'B', 'C' -> Color(0xFFFFB020)
                        else -> Color(0xFFFF5A5A)
                    }
                    Row(Modifier.padding(vertical = 8.dp)) {
                        Text(grade, color = gradeColor, fontSize = 48.sp, fontWeight = FontWeight.Bold, fontFamily = TerminalFont)
                        Column(Modifier.padding(start = 16.dp, top = 8.dp)) {
                            Text(target, color = c.text, fontSize = 13.sp)
                            Text(
                                stringResource(R.string.summary, checks.count { it.status == Status.FAIL }, checks.count { it.status == Status.WARN }),
                                color = c.textDim, fontSize = 12.sp,
                            )
                        }
                    }
                    checks.sortedBy { it.status.ordinal.let { o -> if (o == 0) 2 else if (o == 2) 0 else o } }.forEach { ch ->
                        val (mark, color) = when (ch.status) {
                            Status.PASS -> "✓" to Color(0xFF3DDC84)
                            Status.WARN -> "!" to Color(0xFFFFB020)
                            Status.FAIL -> "✗" to Color(0xFFFF5A5A)
                            Status.INFO -> "i" to c.textDim
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(mark, color = color, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                            Column {
                                Text(stringResource(title(ch.id)), color = c.text, fontSize = 14.sp)
                                if (ch.value.isNotEmpty()) Text(ch.value, color = c.textDim, fontSize = 11.sp, fontFamily = TerminalFont, maxLines = 4)
                                if (ch.status == Status.FAIL || ch.status == Status.WARN) {
                                    fix(ch.id)?.let { Text("→ " + stringResource(it), color = c.accent, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
