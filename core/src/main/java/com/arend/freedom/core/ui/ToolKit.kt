package com.arend.freedom.core.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.R
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont

/** Small, shared building blocks so every Freedom tool looks the same. */

/** Pages of the apps in the Freedom wiki: this plus the app's catalog id. */
const val WIKI_APPS = "https://3mersu.github.io/freedom/apps/"

/** [helpId] is the app's catalog id: it shows a Help button that opens the app's page in the wiki. */
@Composable
fun ToolScreen(title: String, subtitle: String? = null, helpId: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalFreedomColors.current
    Column(Modifier.fillMaxSize().background(c.background).imePadding()) {
        Row(Modifier.fillMaxWidth().background(c.panel).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                if (subtitle != null) Text(subtitle, color = c.textDim, fontSize = 12.sp)
            }
            if (helpId != null) HelpButton(helpId)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun HelpButton(id: String) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    Text(
        stringResource(R.string.freedom_help),
        color = c.accent,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        modifier = Modifier
            .clickable {
                // Fails only on a device without any browser.
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$WIKI_APPS$id/"))) }
            }
            .padding(12.dp, 8.dp),
    )
}

@Composable
fun ToolLabel(text: String) {
    Text(text, color = LocalFreedomColors.current.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
}

@Composable
fun ToolField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    singleLine: Boolean = true,
    number: Boolean = false,
    modifier: Modifier = Modifier,
    /** Hides the text and tells the keyboard not to learn or suggest it. */
    password: Boolean = false,
    /** Keyboard action button (e.g. Go, Search). */
    imeAction: ImeAction = ImeAction.Default,
    /** Called when the keyboard action button is pressed. */
    onImeAction: (() -> Unit)? = null,
) {
    val c = LocalFreedomColors.current
    BasicTextField(
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        textStyle = TextStyle(color = c.text, fontFamily = TerminalFont, fontSize = 14.sp),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = imeAction,
            keyboardType = when {
                password -> KeyboardType.Password
                number -> KeyboardType.Number
                else -> KeyboardType.Ascii
            },
        ),
        keyboardActions = if (onImeAction != null) KeyboardActions(
            onGo = { onImeAction() }, onSearch = { onImeAction() }, onDone = { onImeAction() }, onSend = { onImeAction() },
        ) else KeyboardActions.Default,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (singleLine) 0.dp else 90.dp)
            .background(c.surface, RoundedCornerShape(4.dp))
            .padding(10.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(hint, color = c.textDim, fontSize = 14.sp, fontFamily = TerminalFont)
            inner()
        },
    )
}

@Composable
fun ToolCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalFreedomColors.current
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange, colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.textDim))
        Text(label, color = c.text, fontSize = 14.sp)
    }
}

@Composable
fun ToolButton(label: String, enabled: Boolean = true, primary: Boolean = true, onClick: () -> Unit) {
    val c = LocalFreedomColors.current
    Text(
        label,
        color = when { !enabled -> c.textDim; primary -> c.background; else -> c.text },
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(if (primary && enabled) c.accent else Color.Transparent, RoundedCornerShape(4.dp))
            .border(1.dp, if (enabled) c.accent else c.textDim.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

@Composable
fun ToolButtons(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

/** Monospace output box; tap to copy everything. */
@Composable
fun ToolOutput(text: String) {
    if (text.isEmpty()) return
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    Text(
        text,
        color = c.text,
        fontFamily = TerminalFont,
        fontSize = 12.sp,
        softWrap = false,
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surface, RoundedCornerShape(4.dp))
            .clickable { copyToClipboard(context, text) }
            .horizontalScroll(rememberScrollState())
            .padding(10.dp),
    )
}

fun copyToClipboard(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Freedom", text))
}
