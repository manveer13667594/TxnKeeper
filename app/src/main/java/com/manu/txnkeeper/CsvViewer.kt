package com.manu.txnkeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.manu.manudesignsystem.components.ManuOutlineButton
import com.manu.manudesignsystem.components.ManuTextField
import com.manu.txnkeeper.ui.theme.ExpenseColor
import com.manu.txnkeeper.ui.theme.IncomeColor

private val ROW_NUMBER_WIDTH = 44.dp

/**
 * A full-screen spreadsheet-style look at a CSV: a header that stays in place, row numbers, grid lines,
 * both-way scrolling and a search box. Every row of [table] is in it. Tap a row to see its long text in
 * full. Income and Expense are coloured the same as in the app.
 */
@Composable
fun CsvViewerDialog(title: String, table: CsvTable, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var openRow by remember { mutableIntStateOf(-1) }
    val shown = remember(table, query) { table.search(query) }
    val widths = remember(table) { table.widthsInChars().map { (it * 8 + 24).dp } }
    val typeColumn = remember(table) { table.columnOf("Type") }
    val amountColumn = remember(table) { table.columnOf("Amount") }
    val horizontal = rememberScrollState()
    val scheme = MaterialTheme.colorScheme
    val line = scheme.onSurface.copy(alpha = 0.12f)

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = (if (query.isBlank()) plural(table.rows.size, "row")
                            else "${shown.size} of ${plural(table.rows.size, "row")}") +
                                    " · ${plural(table.columns, "column")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    ManuOutlineButton(onClick = onClose) { Text("Close") }
                }
                ManuTextField(
                    value = query,
                    onValueChange = { query = it; openRow = -1 },
                    placeholder = { Text("Search in this file", maxLines = 1) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                )

                // One horizontal scroll holds the header and the rows, so they move together while
                // the header stays at the top when the rows scroll up and down
                Box(modifier = Modifier.weight(1f).fillMaxWidth().horizontalScroll(horizontal)) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        ViewerRow(
                            number = "#", cells = List(table.columns) { table.header.getOrNull(it).orEmpty() },
                            widths = widths, background = scheme.primary.copy(alpha = 0.14f), line = line,
                            bold = true, expanded = false, typeColumn = -1, amountColumn = -1
                        )
                        if (shown.isEmpty()) {
                            Text(
                                "No row has \"${query.trim()}\" in it.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(shown.size) { n ->
                                val i = shown[n]
                                ViewerRow(
                                    // The header row is not numbered, so the first transaction is row 1
                                    number = (i + 1).toString(),
                                    cells = List(table.columns) { table.cell(i, it) },
                                    widths = widths,
                                    background = if (n % 2 == 1) scheme.onSurface.copy(alpha = 0.04f) else Color.Transparent,
                                    line = line, bold = false, expanded = openRow == i,
                                    typeColumn = typeColumn, amountColumn = amountColumn,
                                    modifier = Modifier.clickable { openRow = if (openRow == i) -1 else i }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A small, still-scrollable-sideways copy of the table with only its first [maxRows] rows, for
 * previews. Same look as the full viewer.
 */
@Composable
fun CsvTablePreview(table: CsvTable, modifier: Modifier = Modifier, maxRows: Int = 5) {
    val widths = remember(table) { table.widthsInChars().map { (it * 8 + 24).dp } }
    val typeColumn = remember(table) { table.columnOf("Type") }
    val amountColumn = remember(table) { table.columnOf("Amount") }
    val scheme = MaterialTheme.colorScheme
    val line = scheme.onSurface.copy(alpha = 0.12f)
    Column(modifier = modifier.horizontalScroll(rememberScrollState())) {
        ViewerRow(
            number = "#", cells = List(table.columns) { table.header.getOrNull(it).orEmpty() },
            widths = widths, background = scheme.primary.copy(alpha = 0.14f), line = line,
            bold = true, expanded = false, typeColumn = -1, amountColumn = -1
        )
        for (i in 0 until minOf(maxRows, table.rows.size)) {
            ViewerRow(
                number = (i + 1).toString(), cells = List(table.columns) { table.cell(i, it) },
                widths = widths,
                background = if (i % 2 == 1) scheme.onSurface.copy(alpha = 0.04f) else Color.Transparent,
                line = line, bold = false, expanded = false,
                typeColumn = typeColumn, amountColumn = amountColumn
            )
        }
    }
}

@Composable
private fun ViewerRow(
    number: String,
    cells: List<String>,
    widths: List<androidx.compose.ui.unit.Dp>,
    background: Color,
    line: Color,
    bold: Boolean,
    expanded: Boolean,
    typeColumn: Int,
    amountColumn: Int,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier = modifier.background(background).height(IntrinsicSize.Min)) {
        ViewerCell(number, ROW_NUMBER_WIDTH, line, scheme.onSurfaceVariant, bold, false, TextAlign.Center)
        cells.forEachIndexed { c, text ->
            val kind = cells.getOrNull(typeColumn)?.trim()?.uppercase()
            val color = when {
                c != typeColumn && c != amountColumn -> scheme.onSurface
                kind == "INCOME" -> IncomeColor
                kind == "EXPENSE" -> ExpenseColor
                else -> scheme.onSurface
            }
            ViewerCell(
                text, widths.getOrElse(c) { 96.dp }, line, color, bold, expanded,
                if (c == amountColumn) TextAlign.End else TextAlign.Start
            )
        }
    }
}

@Composable
private fun ViewerCell(
    text: String,
    width: androidx.compose.ui.unit.Dp,
    line: Color,
    color: Color,
    bold: Boolean,
    expanded: Boolean,
    align: TextAlign
) {
    Text(
        text = text,
        color = color,
        fontSize = 13.sp,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = align,
        maxLines = if (expanded) Int.MAX_VALUE else 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .border(0.5.dp, line)
            .padding(horizontal = 8.dp, vertical = 7.dp)
    )
}

private fun plural(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${noun}s"
