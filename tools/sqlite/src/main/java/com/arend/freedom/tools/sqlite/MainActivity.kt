package com.arend.freedom.tools.sqlite

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import com.arend.freedom.core.ui.FreedomActivity

/**
 * Freedom "SQLite Viewer": tables, structure, rows and SQL queries of a database file. Works offline.
 * The state lives in [SqliteViewModel] and the screens in Screens.kt.
 */
class MainActivity : FreedomActivity() {
    private val model: SqliteViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) model.open(sharedFiles(intent))
        setFreedomContent {
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::open)
            val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                if (uri != null) model.saveCopy(uri)
            }
            SqliteScreen(
                model,
                // Android doesn't know the type of most of these files.
                onPick = { picker.launch(arrayOf("*/*")) },
                onSaveCopy = { name -> saver.launch(name) },
                onLeave = ::finish,
            )
        }
    }

    private fun sharedFiles(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_VIEW -> listOfNotNull(intent.data)
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }.filter { it.scheme == "content" } // Never file://, which could point at this app's own files.
}
