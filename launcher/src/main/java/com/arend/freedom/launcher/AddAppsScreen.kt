package com.arend.freedom.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.FreedomApp
import com.arend.freedom.core.FreedomContract
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont

/**
 * Lets the user pick regular Android apps (Termux, browser…) to show in the Freedom menu,
 * so they never have to leave Freedom to use them.
 */
@Composable
fun AddAppsScreen(apps: List<FreedomApp>, onToggle: (FreedomApp, Boolean) -> Unit, onClose: () -> Unit) {
    val c = LocalFreedomColors.current
    var query by remember { mutableStateOf("") }
    val filtered = apps
        .filter { !it.packageName.startsWith(FreedomContract.AUTO_PREFIX) } // already listed automatically
        .filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.add_apps_title),
                color = c.text,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.done),
                color = c.accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onClose).padding(10.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = TextStyle(color = c.text, fontFamily = TerminalFont, fontSize = 14.sp),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surface, RoundedCornerShape(4.dp))
                .padding(10.dp),
            decorationBox = { inner ->
                if (query.isEmpty()) Text(stringResource(R.string.add_apps_search), color = c.textDim, fontSize = 14.sp)
                inner()
            },
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(filtered, key = { it.packageName }) { app ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onToggle(app, !app.isExtra) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(app.icon, Modifier.size(32.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = c.text, fontSize = 15.sp)
                        Text(app.packageName, color = c.textDim, fontSize = 11.sp, fontFamily = TerminalFont)
                    }
                    Checkbox(
                        checked = app.isExtra,
                        onCheckedChange = { onToggle(app, it) },
                        colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.textDim),
                    )
                }
            }
        }
    }
}
