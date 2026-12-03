package com.manu.txnkeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.manu.manudesignsystem.components.ManuButton
import com.manu.manudesignsystem.components.ManuCard
import com.manu.manudesignsystem.components.ManuOutlineButton
import com.manu.manudesignsystem.components.ManuTextButton
import com.manu.manudesignsystem.theme.ManuDesignSystem
import com.manu.txnkeeper.ui.theme.IncomeColor

/*
 * What happens after an import: the "Importing… / result" popup, and the "Last import" card that
 * stays under the Import button.
 */

/** How many added transactions the popup itself lists; all of them are listed on the screen under it. */
private const val POPUP_ROWS = 3

/** Where the import popup is. null = closed. */
sealed interface ImportProgress {
    data object Working : ImportProgress

    /** [result] holds the newly added transactions to show; it is null when the import failed with an error. */
    data class Done(val report: ImportReport, val result: ImportResult? = null) : ImportProgress
}

@Composable
private fun outcomeIcon(outcome: ImportOutcome): Pair<ImageVector, Color> = when (outcome) {
    ImportOutcome.ADDED -> Icons.Default.CheckCircle to IncomeColor
    ImportOutcome.NOTHING_NEW -> Icons.Default.Info to MaterialTheme.colorScheme.onSurfaceVariant
    ImportOutcome.FAILED -> Icons.Default.Error to MaterialTheme.colorScheme.error
}

/**
 * Shown after a file is picked. It stays until the user closes it. [onViewTransactions] is offered
 * only when the import changed something.
 */
@Composable
fun ImportDialog(progress: ImportProgress, onDone: () -> Unit, onViewTransactions: () -> Unit) {
    val working = progress is ImportProgress.Working
    Dialog(
        onDismissRequest = { if (!working) onDone() },
        properties = DialogProperties(dismissOnClickOutside = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            when (progress) {
                is ImportProgress.Working -> Row(
                    modifier = Modifier.padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Text("Importing…", style = MaterialTheme.typography.titleMedium)
                }

                is ImportProgress.Done -> ImportResultContent(progress, onDone, onViewTransactions)
            }
        }
    }
}

@Composable
private fun ImportResultContent(done: ImportProgress.Done, onDone: () -> Unit, onViewTransactions: () -> Unit) {
    val report = done.report
    val result = done.result
    val (icon, tint) = outcomeIcon(report.outcome)
    val changed = report.outcome == ImportOutcome.ADDED
    val table = result?.fileTable
    var viewing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // The details scroll if they are long; the buttons below always stay in view
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(56.dp))
                Text(report.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text(report.message, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }

            report.facts.forEach { fact ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        fact.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        fact.value,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            // What was added, and where to find it: the list is in date order, not import order
            if (result != null && result.addedSample.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                        .padding(14.dp)
                ) {
                    Text(
                        "Added",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    result.addedSample.take(POPUP_ROWS).forEach { PreviewRow(it) }
                    val more = result.imported - POPUP_ROWS.coerceAtMost(result.addedSample.size)
                    if (more > 0) Text(
                        "…and $more more",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val oldest = result.oldestAdded
                val newest = result.newestAdded
                if (oldest != null && newest != null) {
                    val first = formatDateLong(oldest)
                    val last = formatDateLong(newest)
                    Text(
                        text = (if (first == last) "Dated $first. " else "Dated $first to $last. ") +
                                "Your list is in date order, so look under these dates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (report.problems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    report.problems.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (changed) {
            ManuButton(modifier = Modifier.fillMaxWidth(), onClick = onViewTransactions) { Text("See imported transactions") }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (table != null) ManuTextButton(onClick = { viewing = true }) { Text("View file") }
                ManuTextButton(onClick = onDone) { Text("Done") }
            }
        } else {
            // Even when nothing was added (or the file was refused) the file can be looked at, to see why
            if (table != null) ManuOutlineButton(modifier = Modifier.fillMaxWidth(), onClick = { viewing = true }) { Text("View file") }
            ManuButton(modifier = Modifier.fillMaxWidth(), onClick = onDone) { Text("Done") }
        }
        if (viewing && table != null) CsvViewerDialog("Imported file", table, onClose = { viewing = false })
    }
}

private const val CARD_ROWS = 5

/**
 * Under the Import button, so the result stays after the popup is closed. It lists the transactions
 * that were just added (the first few, and "See all"), so they can be found without searching the
 * transaction list. [onOpenList] goes to that list.
 */
@Composable
fun LastImportCard(
    done: ImportProgress.Done,
    onDetails: () -> Unit,
    onOpenList: () -> Unit,
    modifier: Modifier = Modifier
) {
    val report = done.report
    val added = done.result?.addedSample.orEmpty()
    var seeAll by remember { mutableStateOf(false) }
    val fileTable = done.result?.fileTable
    var viewing by remember { mutableStateOf(false) }
    val (icon, tint) = outcomeIcon(report.outcome)
    ManuCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(vertical = ManuDesignSystem.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(report.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        report.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ManuTextButton(onClick = onDetails) { Text("Details") }
            }
            if (added.isNotEmpty()) {
                Text(
                    "Just imported",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                added.take(CARD_ROWS).forEach { PreviewRow(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val total = done.result?.imported ?: added.size
                    if (total > CARD_ROWS) ManuTextButton(onClick = { seeAll = true }) { Text("See all $total") }
                    ManuTextButton(onClick = onOpenList) { Text("Open transaction list") }
                }
            }
            if (fileTable != null) ManuTextButton(onClick = { viewing = true }) { Text("View whole file as table") }
        }
    }

    if (viewing && fileTable != null) CsvViewerDialog("Imported file", fileTable, onClose = { viewing = false })

    if (seeAll) {
        val total = done.result?.imported ?: added.size
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { seeAll = false },
            confirmButton = { ManuTextButton(onClick = { seeAll = false }) { Text("Close") } },
            title = { Text(if (total == 1) "1 transaction imported" else "$total transactions imported") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn {
                    items(added.size) { i -> PreviewRow(added[i]) }
                    if (total > added.size) item {
                        Text(
                            "…and ${total - added.size} older ones",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        )
    }
}
