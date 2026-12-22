package com.arend.freedom.launcher

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.Sites
import com.arend.freedom.core.WebApp
import com.arend.freedom.core.WebAppStore
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel

/**
 * Add or edit a web app, straight from the launcher. Writes to Freedom/webapps/<slug>/
 * (package.info + icon.png). [editing] null = create a new one.
 */
@Composable
fun WebAppDialog(editing: WebApp?, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var url by remember { mutableStateOf(editing?.url ?: "") }
    var tags by remember { mutableStateOf(editing?.tags?.joinToString(", ") ?: "") }
    var iconUri by remember { mutableStateOf<Uri?>(null) }
    var keepIcon by remember { mutableStateOf(editing?.icon() != null) }
    var error by remember { mutableStateOf<Int?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) { iconUri = uri; keepIcon = true }
    }

    val preview = remember(iconUri, keepIcon, editing?.slug) {
        runCatching {
            when {
                iconUri != null -> context.contentResolver.openInputStream(iconUri!!)?.use { BitmapFactory.decodeStream(it) }
                keepIcon -> editing?.icon()?.let { BitmapFactory.decodeFile(it.path) }
                else -> null
            }?.asImageBitmap()
        }.getOrNull()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (editing == null) R.string.webapp_add else R.string.webapp_edit)) },
        text = {
            Column {
                ToolLabel(stringResource(R.string.webapp_name))
                ToolField(name, { name = it }, "Site")
                Spacer(Modifier.padding(4.dp))
                ToolLabel(stringResource(R.string.webapp_url))
                ToolField(url, { url = it; error = null }, "example.com")
                error?.let { Text(stringResource(it), color = c.accent, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.padding(4.dp))
                ToolLabel(stringResource(R.string.webapp_tags))
                ToolField(tags, { tags = it }, "ctf, training, hacker")
                Spacer(Modifier.padding(4.dp))
                ToolLabel(stringResource(R.string.webapp_icon))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (preview != null) {
                        Image(preview, null, Modifier.size(40.dp).background(c.surface))
                    } else {
                        Box(
                            Modifier.size(40.dp).background(c.accent),
                            contentAlignment = Alignment.Center,
                        ) { Text(name.take(1).uppercase().ifBlank { "?" }, color = c.background, fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(R.string.webapp_choose_icon),
                        color = c.accent, fontSize = 14.sp,
                        modifier = Modifier.clickable { picker.launch("image/*") }.padding(6.dp),
                    )
                    if (preview != null) Text(
                        stringResource(R.string.webapp_remove_icon),
                        color = c.textDim, fontSize = 14.sp,
                        modifier = Modifier.clickable { iconUri = null; keepIcon = false }.padding(6.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (Sites.normalizeUrl(url) == null) { error = R.string.webapp_invalid; return@TextButton }
                val tagList = WebAppStore.parseTags(tags)
                val saved = WebAppStore.save(context, name, url, iconUri, tagList, slug = editing?.slug)
                if (saved == null) { error = R.string.webapp_needs_storage; return@TextButton }
                // Edit where the user cleared the icon: drop the file too.
                if (editing != null && iconUri == null && !keepIcon) WebAppStore.clearIcon(saved.slug)
                onSaved(); onDismiss()
            }) { Text(stringResource(R.string.webapp_save), color = c.accent) }
        },
        dismissButton = {
            Row {
                if (editing != null) TextButton(onClick = {
                    WebAppStore.remove(editing.slug); onSaved(); onDismiss()
                }) { Text(stringResource(R.string.webapp_delete), color = c.textDim) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.webapp_cancel), color = c.text) }
            }
        },
        containerColor = c.surface,
        titleContentColor = c.text,
    )
}
