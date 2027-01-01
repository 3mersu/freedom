package com.arend.freedom.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.R
import com.arend.freedom.core.theme.LocalFreedomColors

/**
 * Shared "Use Termux" control for Freedom tools. It is a plain checkbox plus a one-line status and,
 * underneath, the specific advantage Termux brings to this tool. The tool owns the state and the
 * logic (install / permission / run); this composable only shows it, so every tool looks the same.
 *
 * @param status short line under the row (e.g. "Termux ready", "nmap not installed"); null hides it.
 * @param isError colours the status line as a problem rather than information.
 * @param advantage why Termux helps in this tool, shown dim; null hides it.
 */
@Composable
fun TermuxOption(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    status: String? = null,
    isError: Boolean = false,
    advantage: String? = null,
    enabled: Boolean = true,
) {
    val c = LocalFreedomColors.current
    Column(Modifier.fillMaxWidth()) {
        ToolCheck(stringResource(R.string.termux_use), checked) { if (enabled) onCheckedChange(it) }
        if (status != null) {
            Text(
                status,
                color = if (isError) c.textDim else c.accent,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (advantage != null && checked) {
            Text(advantage, color = c.textDim, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 2.dp))
        }
    }
}

/**
 * Consent dialog the tool shows before it installs Termux or a package — nothing is installed
 * without the user tapping [confirmLabel]. Reused so every tool asks for consent the same way.
 */
@Composable
fun TermuxConsentDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalFreedomColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.panel,
        title = { Text(title, color = c.text, fontWeight = FontWeight.Bold) },
        text = { Text(message, color = c.textDim, fontSize = 14.sp) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = c.accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.termux_cancel), color = c.textDim) } },
    )
}
