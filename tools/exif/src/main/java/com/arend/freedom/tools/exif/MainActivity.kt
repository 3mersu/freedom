package com.arend.freedom.tools.exif

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.ui.FreedomActivity
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolOutput
import com.arend.freedom.core.ui.ToolScreen
import com.arend.freedom.core.ui.copyToClipboard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Freedom "Metadata Viewer": what a file reveals about who made it, where, when and with what.
 * Works offline. The state lives in [ExifViewModel]; this file is only the UI.
 * The app joins the Freedom menu through the contract in AndroidManifest.xml (no code registration).
 */
class MainActivity : FreedomActivity() {
    private val viewer: ExifViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) viewer.open(sharedFiles(intent))
        setFreedomContent {
            val state by viewer.state.collectAsState()
            // The system file picker, not the photo picker: that one always removes the GPS position.
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), viewer::open)
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                viewer.load()
            }
            ExifScreen(
                state,
                onPick = { picker.launch(arrayOf("*/*")) },
                onShow = viewer::show,
                onAllowLocation = { permission.launch(locationPermissions()) },
            )
        }
    }

    private fun sharedFiles(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }.filter { it.scheme == "content" } // Never file://, which could point at this app's own files.

    private fun locationPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.ACCESS_MEDIA_LOCATION)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION)
        else -> emptyArray()
    }
}

@Composable
internal fun ExifScreen(state: ExifState, onPick: () -> Unit, onShow: (Int) -> Unit, onAllowLocation: () -> Unit) {
    val c = LocalFreedomColors.current
    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle)) {
        ToolButtons { ToolButton(stringResource(R.string.pick), onClick = onPick) }
        if (state.uris.size > 1) {
            ToolButtons {
                ToolButton("<", primary = false, enabled = state.index > 0) { onShow(state.index - 1) }
                Text("${state.index + 1}/${state.uris.size}", color = c.text, fontSize = 14.sp)
                ToolButton(">", primary = false, enabled = state.index < state.uris.lastIndex) { onShow(state.index + 1) }
            }
        }
        if (state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
        }
        state.examined?.let { FileResult(it, state.canSeeLocation, onAllowLocation) }
        Text(stringResource(R.string.disclaimer), color = c.textDim, fontSize = 11.sp)
    }
}

@Composable
private fun FileResult(examined: Examined, canSeeLocation: Boolean, onAllowLocation: () -> Unit) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    val file = examined.file
    if (file == null) {
        Text(stringResource(R.string.open_failed), color = c.textDim, fontSize = 13.sp)
        return
    }
    examined.preview?.let {
        Image(
            it.asImageBitmap(), contentDescription = file.name,
            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
        )
    }

    val fileRows = listOfNotNull(
        stringResource(R.string.name) to file.name,
        stringResource(R.string.size) to Formatter.formatFileSize(context, file.size),
        stringResource(R.string.kind) to (file.kind?.label ?: stringResource(R.string.unknown)),
        file.type?.let { stringResource(R.string.type) to it },
        file.modified?.let { stringResource(R.string.file_date) to SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(Date(it)) },
        if (examined.width > 0) stringResource(R.string.dimensions) to "${examined.width} × ${examined.height}" else null,
        "MD5" to file.md5,
        "SHA-1" to file.sha1,
        "SHA-256" to file.sha256,
    )
    ToolLabel(stringResource(R.string.file))
    ToolOutput(table(fileRows))
    // Android blanks the GPS position of the copy it gives, and that changes every hash.
    if (!canSeeLocation && file.kind?.reader.let { it == Reader.PHOTO || it == Reader.MEDIA }) {
        Text(stringResource(R.string.hash_changed), color = c.textDim, fontSize = 12.sp)
    }
    if (file.disguised) {
        Text(
            stringResource(R.string.disguised, file.kind?.label ?: stringResource(R.string.unknown)),
            color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp,
        )
    }

    val report = examined.report
    if (report == null) {
        Text(
            stringResource(if (file.tooLarge) R.string.too_large else R.string.unsupported),
            color = c.textDim, fontSize = 13.sp,
        )
        ToolButtons {
            ToolButton(stringResource(R.string.copy_report), primary = false) { copyToClipboard(context, table(fileRows)) }
        }
        return
    }

    val at = report.position
    val placeRows = if (at == null) emptyList() else listOfNotNull(
        stringResource(R.string.coordinates) to at.coordinates,
        at.altitude?.let { stringResource(R.string.altitude) to it },
        at.direction?.let { stringResource(R.string.direction) to it },
    )
    // Only photos and videos carry a place.
    val mayHavePlace = at != null || file.kind?.reader.let { it == Reader.PHOTO || it == Reader.MEDIA }
    if (mayHavePlace) ToolLabel(stringResource(R.string.location))
    when {
        !mayHavePlace -> Unit
        at != null -> {
            ToolOutput(table(placeRows))
            ToolButtons {
                ToolButton(stringResource(R.string.open_map)) { openMap(context, at) }
                ToolButton(stringResource(R.string.copy_coordinates), primary = false) {
                    copyToClipboard(context, at.coordinates)
                }
            }
        }
        canSeeLocation -> Text(stringResource(if (examined.untouched) R.string.no_location else R.string.location_uncertain), color = c.textDim, fontSize = 13.sp)
        else -> {
            Text(stringResource(R.string.location_hidden), color = c.textDim, fontSize = 13.sp)
            ToolButtons { ToolButton(stringResource(R.string.allow_location), onClick = onAllowLocation) }
        }
    }

    val factRows = report.facts.map { (fact, value) -> stringResource(label(fact)) to value }
    ToolLabel(stringResource(R.string.summary))
    if (factRows.isEmpty()) Text(stringResource(R.string.no_metadata), color = c.textDim, fontSize = 13.sp)
    else ToolOutput(table(factRows))

    val sections = listOf(
        stringResource(R.string.file) to fileRows,
        stringResource(R.string.location) to placeRows,
        stringResource(R.string.summary) to factRows,
    ) + report.groups.map { it.name to it.tags }
    var showAll by rememberSaveable(file.sha256) { mutableStateOf(false) }
    ToolButtons {
        ToolButton(stringResource(if (showAll) R.string.hide_all else R.string.show_all), primary = false) { showAll = !showAll }
        ToolButton(stringResource(R.string.copy_report), primary = false) {
            copyToClipboard(
                context,
                sections.filter { it.second.isNotEmpty() }.joinToString("\n\n") { (name, rows) -> "[$name]\n${table(rows)}" },
            )
        }
    }
    if (showAll) report.groups.forEach {
        ToolLabel(it.name)
        ToolOutput(table(it.tags))
    }
}

private fun label(fact: Fact): Int = when (fact) {
    Fact.TITLE -> R.string.title
    Fact.SUBJECT -> R.string.subject
    Fact.KEYWORDS -> R.string.keywords
    Fact.LAST_AUTHOR -> R.string.last_author
    Fact.COMPANY -> R.string.company
    Fact.TAKEN -> R.string.taken
    Fact.CREATED -> R.string.created
    Fact.PRINTED -> R.string.printed
    Fact.ALBUM -> R.string.album
    Fact.DURATION -> R.string.duration
    Fact.PAGES -> R.string.pages
    Fact.REVISIONS -> R.string.revisions
    Fact.TEMPLATE -> R.string.template
    Fact.MODIFIED -> R.string.modified
    Fact.GPS_TIME -> R.string.gps_time
    Fact.CAMERA -> R.string.camera
    Fact.LENS -> R.string.lens
    Fact.SERIAL -> R.string.serial
    Fact.SOFTWARE -> R.string.software
    Fact.EXPOSURE -> R.string.exposure
    Fact.AUTHOR -> R.string.author
    Fact.COPYRIGHT -> R.string.copyright
    Fact.DESCRIPTION -> R.string.description
    Fact.COMMENT -> R.string.comment
}

/** The user's map app, or OpenStreetMap in the browser when there is none. */
private fun openMap(context: Context, at: Position) {
    val point = "%.6f,%.6f".format(Locale.ROOT, at.latitude, at.longitude)
    val (lat, lon) = point.split(",")
    listOf(
        "geo:$point?q=$point",
        "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=17/$lat/$lon",
    ).firstOrNull { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }.isSuccess }
}
