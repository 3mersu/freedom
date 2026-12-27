package com.arend.freedom.tools.sqlite

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arend.freedom.core.theme.LocalFreedomColors
import com.arend.freedom.core.theme.TerminalFont
import com.arend.freedom.core.ui.ToolButton
import com.arend.freedom.core.ui.ToolButtons
import com.arend.freedom.core.ui.ToolCheck
import com.arend.freedom.core.ui.ToolField
import com.arend.freedom.core.ui.ToolLabel
import com.arend.freedom.core.ui.ToolScreen
import com.arend.freedom.core.ui.copyToClipboard

private val Red = Color(0xFFFF5A5A)
private val Yellow = Color(0xFFFFB020)

private const val HELP = "sqlite"
/** With fewer tables than this, a filter is only in the way. */
private const val FILTER_FROM = 12

/** A question that must be answered before something that can't be taken back. */
private class Question(val title: String, val text: String, val yes: String, val action: () -> Unit)

@Composable
internal fun SqliteScreen(m: SqliteViewModel, onPick: () -> Unit, onSaveCopy: (String) -> Unit, onLeave: () -> Unit) {
    var question by remember { mutableStateOf<Question?>(null) }
    var showSql by rememberSaveable { mutableStateOf(false) }
    val open = m.file as? FileState.Open
    val table = m.table
    val row = m.row

    val leaveTitle = stringResource(R.string.unsaved_title)
    val leaveText = stringResource(R.string.unsaved_text)
    val leaveYes = stringResource(R.string.discard)
    fun leaving(action: () -> Unit) {
        if (open?.unsaved == true) question = Question(leaveTitle, leaveText, leaveYes, action) else action()
    }

    BackHandler(open?.unsaved == true) { leaving(onLeave) }
    BackHandler(open != null && showSql) { showSql = false }
    BackHandler(table != null && !showSql) { m.closeTable() }
    BackHandler(row != null) { m.closeRow() }

    // Keeps the scroll position and the filter of a screen while another one is over it.
    val screens = rememberSaveableStateHolder()
    when {
        row != null -> RowScreen(row, m::closeRow)
        open != null && showSql -> screens.SaveableStateProvider("sql") {
            SqlScreen(m, open, onTables = { showSql = false }, ask = { question = it })
        }
        open != null && table != null -> screens.SaveableStateProvider("table ${table.entry.name}") {
            TableScreen(m, table, onSql = { query -> m.sql = query; showSql = true })
        }
        else -> screens.SaveableStateProvider("file") {
            FileScreen(m, onPick = { leaving(onPick) }, onSaveCopy, onSql = { showSql = true }, ask = { question = it })
        }
    }

    question?.let { q ->
        val c = LocalFreedomColors.current
        AlertDialog(
            onDismissRequest = { question = null },
            title = { Text(q.title) },
            text = { Text(q.text) },
            confirmButton = {
                TextButton(onClick = { question = null; q.action() }) { Text(q.yes, color = Red) }
            },
            dismissButton = { TextButton(onClick = { question = null }) { Text(stringResource(R.string.cancel), color = c.text) } },
            containerColor = c.surface,
            titleContentColor = c.text,
            textContentColor = c.textDim,
        )
    }
}

// ---------------- File and tables ----------------

@Composable
private fun FileScreen(
    m: SqliteViewModel,
    onPick: () -> Unit,
    onSaveCopy: (String) -> Unit,
    onSql: () -> Unit,
    ask: (Question) -> Unit,
) {
    val context = LocalContext.current
    ToolScreen(stringResource(R.string.app_name), stringResource(R.string.subtitle), helpId = HELP) {
        val state = m.file
        ToolButtons {
            ToolButton(stringResource(if (state is FileState.Open) R.string.open_other else R.string.open), primary = state !is FileState.Open, onClick = onPick)
            if (state is FileState.Open) ToolButton(stringResource(R.string.run_sql), onClick = onSql)
        }
        when (state) {
            FileState.None -> {
                Note(stringResource(R.string.start))
                Note(stringResource(R.string.start_wal))
            }
            is FileState.Copying -> {
                Progress(state.size?.takeIf { it > 0 }?.let { state.read.toFloat() / it })
                val read = Formatter.formatFileSize(context, state.read)
                Note(state.size?.let { stringResource(R.string.copying_of, read, Formatter.formatFileSize(context, it)) } ?: stringResource(R.string.copying, read))
            }
            is FileState.Failed -> Failure(
                stringResource(
                    when (state.problem) {
                        Problem.NOT_SQLITE -> R.string.not_sqlite
                        Problem.NO_SPACE -> R.string.no_space
                        Problem.UNREADABLE -> R.string.unreadable
                        Problem.BROKEN -> R.string.broken
                    },
                ),
                state.detail,
            )
            is FileState.Open -> OpenFile(m, state, onSaveCopy, ask)
        }
        Note(stringResource(R.string.disclaimer), small = true)
    }
}

@Composable
private fun OpenFile(m: SqliteViewModel, state: FileState.Open, onSaveCopy: (String) -> Unit, ask: (Question) -> Unit) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(state.name, color = c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Note(Formatter.formatFileSize(context, state.size) + if (state.hasWal) " + WAL" else "")
        Mode(state)
    }
    if (state.separate && !state.hasWal) Note(stringResource(R.string.missing_wal))
    Writing(m, state, onSaveCopy, ask)

    val tables = state.entries.count { !it.view }
    val views = state.entries.size - tables
    ToolLabel(
        listOfNotNull(
            pluralStringResource(R.plurals.tables, tables, tables),
            if (views > 0) pluralStringResource(R.plurals.views, views, views) else null,
        ).joinToString(" · "),
    )
    var filter by rememberSaveable(state.original) { mutableStateOf("") }
    if (state.entries.size >= FILTER_FROM) ToolField(filter, { filter = it }, stringResource(R.string.filter))
    state.entries.filter { it.name.contains(filter.trim(), ignoreCase = true) }.forEach { entry ->
        Row(
            Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).clickable { m.openTable(entry) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(entry.name, Modifier.weight(1f), color = c.text, fontFamily = TerminalFont, fontSize = 14.sp)
            if (entry.view) Note(stringResource(R.string.view))
        }
    }
}

@Composable
private fun Mode(state: FileState.Open) = Text(
    stringResource(if (state.writable) R.string.writing_on else R.string.read_only),
    color = if (state.writable) Yellow else LocalFreedomColors.current.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp,
)

@Composable
private fun Writing(m: SqliteViewModel, state: FileState.Open, onSaveCopy: (String) -> Unit, ask: (Question) -> Unit) {
    val allowTitle = stringResource(R.string.allow_title)
    val allowText = stringResource(R.string.allow_text)
    val allowYes = stringResource(R.string.allow_yes)
    ToolCheck(stringResource(R.string.allow_writing), state.writable) { on ->
        if (on) ask(Question(allowTitle, allowText, allowYes) { m.allowWriting(true) }) else m.allowWriting(false)
    }
    if (m.busy) Progress(null)
    if (state.unsaved) {
        val replaceTitle = stringResource(R.string.replace_title)
        val replaceText = stringResource(R.string.replace_text, state.name)
        val replaceYes = stringResource(R.string.replace_yes)
        Card(Yellow) {
            Text(stringResource(R.string.unsaved), color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Note(stringResource(if (state.separate) R.string.unsaved_wal_note else R.string.unsaved_note))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton(stringResource(R.string.save_copy), enabled = !m.busy) { onSaveCopy(copyName(state.name)) }
                if (!state.separate) {
                    ToolButton(stringResource(R.string.save_original), enabled = !m.busy, primary = false) {
                        ask(Question(replaceTitle, replaceText, replaceYes, m::saveToOriginal))
                    }
                }
            }
        }
    }
    when (m.notice) {
        null -> Unit
        Notice.SAVED -> Good(stringResource(R.string.saved))
        Notice.COPY_SAVED -> Good(stringResource(R.string.copy_saved))
        Notice.SAVE_DENIED -> Failure(stringResource(R.string.save_denied))
        Notice.SAVE_FAILED -> Failure(stringResource(R.string.save_failed))
    }
}

/** "app.db" gives "app-copy.db". */
private fun copyName(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.take(dot) + "-copy" + name.drop(dot) else "$name-copy.db"
}

// ---------------- One table ----------------

@Composable
private fun TableScreen(m: SqliteViewModel, state: TableState, onSql: (String) -> Unit) {
    var showStructure by rememberSaveable { mutableStateOf(false) }
    ToolScreen(state.entry.name, stringResource(if (state.entry.view) R.string.view else R.string.table), helpId = HELP) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(stringResource(R.string.back), primary = false, onClick = m::closeTable)
            ToolButton(stringResource(R.string.data), primary = !showStructure) { showStructure = false }
            ToolButton(stringResource(R.string.structure), primary = showStructure) { showStructure = true }
            ToolButton("SQL", primary = false) { onSql(state.rows.query) }
        }
        if (showStructure) StructureView(state.structure)
        else RowsView(state.rows, onPage = m::loadTable, onOpen = { m.openRow(state.rows, it) })
    }
}

@Composable
private fun StructureView(structure: Structure?) {
    val c = LocalFreedomColors.current
    if (structure == null) {
        Note(stringResource(R.string.no_structure))
        return
    }
    ToolLabel(pluralStringResource(R.plurals.columns, structure.columns.size, structure.columns.size))
    structure.columns.forEach { column ->
        Column(Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(column.name, color = c.text, fontFamily = TerminalFont, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            val details = listOfNotNull(
                column.type.ifEmpty { stringResource(R.string.no_type) },
                if (column.key) stringResource(R.string.primary_key) else null,
                if (column.notNull) stringResource(R.string.not_null) else null,
                column.default?.let { stringResource(R.string.default_value, it) },
            )
            Text(details.joinToString(" · "), color = c.textDim, fontFamily = TerminalFont, fontSize = 12.sp)
        }
    }
    if (structure.links.isNotEmpty()) {
        ToolLabel(stringResource(R.string.foreign_keys))
        ValueBox(structure.links.joinToString("\n"))
    }
    if (structure.sql.isNotEmpty()) {
        ToolLabel(stringResource(R.string.created_with))
        ValueBox(structure.sql)
    }
    if (structure.extras.isNotEmpty()) {
        ToolLabel(stringResource(R.string.indexes))
        structure.extras.forEach { ValueBox(it) }
    }
    Note(stringResource(R.string.copy_note), small = true)
}

/** A page of rows with its buttons. [onPage] gets the position of the first row. Null when there are no other pages. */
@Composable
private fun RowsView(rows: Rows, onPage: ((Long) -> Unit)?, onOpen: (Int) -> Unit) {
    if (rows.loading) Progress(null)
    if (rows.error != null) Failure(stringResource(R.string.sql_failed), rows.error)
    val page = rows.page ?: return
    if (page.rows.isEmpty()) {
        Note(stringResource(if (page.first == 0L) R.string.no_rows else R.string.no_more_rows))
        if (page.first == 0L) Note(page.columns.joinToString(", "))
    } else {
        val last = page.first + page.rows.size
        ToolLabel(
            if (rows.total != null) stringResource(R.string.rows_of, page.first + 1, last, rows.total)
            else stringResource(R.string.rows, page.first + 1, last),
        )
        GridView(page, onOpen)
    }
    if (onPage != null && (page.first > 0 || page.more)) {
        val size = SqliteViewModel.PAGE
        ToolButtons {
            ToolButton("«", primary = false, enabled = !rows.loading && page.first > 0) { onPage(0) }
            ToolButton("<", primary = false, enabled = !rows.loading && page.first > 0) { onPage((page.first - size).coerceAtLeast(0)) }
            ToolButton(">", primary = false, enabled = !rows.loading && page.more) { onPage(page.first + size) }
            if (rows.total != null) {
                ToolButton("»", primary = false, enabled = !rows.loading && page.more) { onPage((rows.total - 1).coerceAtLeast(0) / size * size) }
            }
        }
    } else if (onPage == null && page.more) {
        Note(stringResource(R.string.only_first, page.rows.size))
    }
    if (page.rows.isNotEmpty()) Note(stringResource(R.string.tap_row), small = true)
}

@Composable
private fun GridView(page: Page, onOpen: (Int) -> Unit) {
    val c = LocalFreedomColors.current
    val grid = remember(page) { Grid(page.columns, page.rows) }
    Column(
        Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(4.dp)).horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max),
    ) {
        GridLine(Modifier.fillMaxWidth().background(c.panel)) {
            withStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.Bold)) { append(grid.header) }
        }
        page.rows.forEachIndexed { index, row ->
            GridLine(Modifier.fillMaxWidth().clickable { onOpen(index) }) {
                grid.line(row).forEachIndexed { i, text ->
                    if (i > 0) append(Grid.GAP)
                    // Tells an empty value from a text that says "NULL".
                    withStyle(SpanStyle(color = if (row[i] is Cell.Null || row[i] is Cell.Blob) c.textDim else c.text)) { append(text) }
                }
            }
        }
    }
    if (grid.shown < page.columns.size) Note(stringResource(R.string.more_columns, grid.shown, page.columns.size))
}

@Composable
private fun GridLine(modifier: Modifier, build: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit) = Text(
    buildAnnotatedString(build),
    modifier.padding(10.dp, 6.dp),
    fontFamily = TerminalFont, fontSize = 12.sp, softWrap = false, maxLines = 1,
)

// ---------------- One row ----------------

@Composable
private fun RowScreen(row: RowState, onBack: () -> Unit) {
    val c = LocalFreedomColors.current
    val context = LocalContext.current
    ToolScreen(stringResource(R.string.row_n, row.number), pluralStringResource(R.plurals.columns, row.columns.size, row.columns.size), helpId = HELP) {
        ToolButtons {
            ToolButton(stringResource(R.string.back), primary = false, onClick = onBack)
            ToolButton(stringResource(R.string.copy_row), primary = false) {
                copyToClipboard(context, row.columns.indices.joinToString("\n") { "${row.columns[it]}: ${full(row.cells[it])}" })
            }
        }
        if (!row.complete) Note(stringResource(R.string.incomplete))
        row.columns.forEachIndexed { i, name ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ToolLabel(name)
                when (val cell = row.cells[i]) {
                    Cell.Null -> ValueBox("NULL", c.textDim)
                    is Cell.Number -> ValueBox(cell.text)
                    is Cell.Text -> {
                        ValueBox(cell.text)
                        if (cell.cut) Note(stringResource(R.string.cut_text, cell.text.codePointCount(0, cell.text.length), cell.size), small = true)
                    }
                    is Cell.Blob -> {
                        ValueBox(Dump.of(cell.hex), copy = cell.hex)
                        val shown = minOf(cell.hex.length / 2, Dump.MAX)
                        Note(
                            if (shown < cell.size) stringResource(R.string.cut_blob, shown, cell.size) else stringResource(R.string.blob_size, cell.size),
                            small = true,
                        )
                    }
                }
            }
        }
        Note(stringResource(R.string.copy_note), small = true)
    }
}

private fun full(cell: Cell) = when (cell) {
    Cell.Null -> "NULL"
    is Cell.Number -> cell.text
    is Cell.Text -> cell.text
    is Cell.Blob -> cell.hex
}

// ---------------- SQL ----------------

@Composable
private fun SqlScreen(m: SqliteViewModel, file: FileState.Open, onTables: () -> Unit, ask: (Question) -> Unit) {
    val focus = LocalFocusManager.current
    val state = m.result
    val statements = remember(m.sql) { Sql.split(m.sql) }
    val danger = statements.maxOfOrNull { it.danger } ?: Danger.NONE
    val dangerTitle = stringResource(if (danger == Danger.WHOLE_TABLE) R.string.danger_table_title else R.string.danger_title)
    val dangerText = stringResource(if (danger == Danger.WHOLE_TABLE) R.string.danger_table_text else R.string.danger_text)
    val dangerSql = statements.filter { it.danger == danger }.joinToString("\n") { it.sql.take(300) }
    val run = stringResource(R.string.run)

    ToolScreen("SQL", file.name, helpId = HELP) {
        ToolButtons { ToolButton(stringResource(R.string.back), primary = false, onClick = onTables) }
        Mode(file)
        ToolField(m.sql, { m.sql = it }, stringResource(R.string.sql_hint), singleLine = false)
        val running = state as? SqlState.Running
        ToolButtons {
            ToolButton(run, enabled = running == null && !m.busy && statements.isNotEmpty()) {
                focus.clearFocus()
                // Without permission to write, the run only explains why it was refused.
                if (danger == Danger.NONE || !file.writable) m.run(statements)
                else ask(Question(dangerTitle, "$dangerText\n\n$dangerSql", run) { m.run(statements) })
            }
            if (running?.canStop == true) ToolButton(stringResource(R.string.stop), primary = false, onClick = m::stop)
        }
        when (state) {
            SqlState.None -> Unit
            is SqlState.Running -> Progress(null)
            is SqlState.Failed -> when (state.reason) {
                SqlFailure.SQLITE -> Failure(stringResource(R.string.sql_failed), state.detail)
                SqlFailure.READ_ONLY -> Failure(stringResource(R.string.sql_read_only))
                SqlFailure.TRANSACTION -> Failure(stringResource(R.string.sql_transaction))
            }
            is SqlState.Done -> {
                if (state.statements > 1) Note(pluralStringResource(R.plurals.statements, state.statements, state.statements))
                if (state.changed != null) Good(pluralStringResource(R.plurals.changed, state.changed, state.changed))
                else if (state.rows == null) Good(stringResource(R.string.done))
                if (file.unsaved && (state.changed != null || state.rows == null)) Note(stringResource(R.string.saved_later))
                state.rows?.let { rows -> RowsView(rows, onPage = if (state.pages) m::loadResult else null, onOpen = { m.openRow(rows, it) }) }
            }
        }
    }
}

// ---------------- Pieces ----------------

/** Wraps long values, unlike ToolOutput: Compose can't draw a line with thousands of characters. Tap to copy. */
@Composable
private fun ValueBox(text: String, color: Color = LocalFreedomColors.current.text, copy: String = text) {
    val context = LocalContext.current
    Text(
        text.ifEmpty { " " },
        color = color,
        fontFamily = TerminalFont,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .background(LocalFreedomColors.current.surface, RoundedCornerShape(4.dp))
            .clickable { copyToClipboard(context, copy) }
            .padding(10.dp),
    )
}

@Composable
private fun Card(color: Color, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().border(1.dp, color, RoundedCornerShape(4.dp)).padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) { content() }

@Composable
private fun Failure(text: String, detail: String = "") = Card(Red) {
    Text(text, color = Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    if (detail.isNotEmpty()) Text(detail, color = LocalFreedomColors.current.text, fontFamily = TerminalFont, fontSize = 12.sp)
}

@Composable
private fun Good(text: String) = Text(text, color = LocalFreedomColors.current.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)

@Composable
private fun Note(text: String, small: Boolean = false) = Text(text, color = LocalFreedomColors.current.textDim, fontSize = if (small) 11.sp else 13.sp)

/** Null when it is not known how much is left. */
@Composable
private fun Progress(part: Float?) {
    val c = LocalFreedomColors.current
    if (part == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
    else LinearProgressIndicator({ part.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = c.accent, trackColor = c.surface)
}
