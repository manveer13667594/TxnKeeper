package com.manu.txnkeeper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything the review screen needs about one scan. */
class ReviewData(
    val imageUri: Uri,
    /** Size of the scanned image in the same pixels as the word boxes. */
    val imageWidth: Int,
    val imageHeight: Int,
    val words: List<OcrWord>,
    /** The text in which every word has its start/end: words joined by spaces, lines by newlines. */
    val text: String,
    /** The labels to start with (word index -> label). */
    val initial: Map<Int, ReviewLabel> = emptyMap(),
    /** What the form gets for every field that the user does not change. */
    val base: ParsedTransaction = ParsedTransaction()
) {
    fun withInitial(labels: Map<Int, ReviewLabel>, base: ParsedTransaction) =
        ReviewData(imageUri, imageWidth, imageHeight, words, text, labels, base)
}

private fun colourOf(label: ReviewLabel): Color = when (label) {
    ReviewLabel.TITLE -> Color(0xFF1E88E5)
    ReviewLabel.AMOUNT -> Color(0xFF43A047)
    ReviewLabel.DATE -> Color(0xFFFB8C00)
    ReviewLabel.TIME -> Color(0xFF8E24AA)
    ReviewLabel.PAYMENT -> Color(0xFF00ACC1)
    ReviewLabel.NOTE -> Color(0xFF757575)
}

/**
 * DEBUG BUILDS ONLY (for now). The scanned photo with every word tappable. Pick a label, then tap or
 * drag over words to mark them; "Next" opens the form with those fields.
 */
@Composable
fun ReviewScreen(outcome: OcrOutcome, onCancel: () -> Unit, onNext: (ParsedTransaction) -> Unit) {
    val review = outcome.review ?: return
    val context = LocalContext.current
    BackHandler(onBack = onCancel)

    val bitmap by produceState<Bitmap?>(null, review.imageUri) {
        value = withContext(Dispatchers.IO) { loadUprightBitmap(context, review.imageUri, 2400) }
    }
    val labels = remember(review) { mutableStateMapOf<Int, ReviewLabel>().apply { putAll(review.initial) } }
    val touched = remember(review) { mutableStateListOf<ReviewLabel>() }
    var active by remember { mutableStateOf(ReviewLabel.TITLE) }
    var moveMode by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var problems by remember { mutableStateOf(emptyList<String>()) }
    var warned by remember { mutableStateOf(false) }

    // Fit the whole image into the area, centred; zoom and pan come on top
    val fit = if (area.width == 0) 1f else minOf(area.width / review.imageWidth.toFloat(), area.height / review.imageHeight.toFloat())
    val originX = (area.width - review.imageWidth * fit) / 2f
    val originY = (area.height - review.imageHeight * fit) / 2f

    fun mark(index: Int, toggle: Boolean) {
        val previous = labels[index]
        if (previous == active) {
            if (!toggle) return
            labels.remove(index)
        } else {
            labels[index] = active
        }
        if (previous != null && previous !in touched) touched.add(previous)
        if (active !in touched) touched.add(active)
        warned = false
    }

    fun wordAtScreen(p: Offset): Int? {
        val ix = ((p.x - pan.x) / zoom - originX) / fit
        val iy = ((p.y - pan.y) / zoom - originY) / fit
        return ReviewLogic.wordAt(review.words, ix, iy, slack = 10f / (fit * zoom))
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Review on image (debug)", style = MaterialTheme.typography.titleMedium)
            Text(
                if (moveMode) "Move mode: drag to move, pinch to zoom." else "Pick a label below, then tap or drag over words to mark them.",
                style = MaterialTheme.typography.bodySmall
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(Color.Black)
                    .clipToBounds()
                    .onSizeChanged { area = it }
                    .pointerInput(moveMode, fit, originX, originY) {
                        if (moveMode) {
                            detectTransformGestures { centroid, delta, factor, _ ->
                                val newZoom = (zoom * factor).coerceIn(1f, 6f)
                                val ratio = newZoom / zoom
                                pan = centroid - (centroid - pan) * ratio + delta
                                zoom = newZoom
                            }
                        } else {
                            detectTapGestures { p -> wordAtScreen(p)?.let { mark(it, toggle = true) } }
                        }
                    }
                    .pointerInput(moveMode, fit, originX, originY) {
                        if (!moveMode) {
                            detectDragGestures { change, _ -> wordAtScreen(change.position)?.let { mark(it, toggle = false) } }
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    withTransform({
                        translate(pan.x, pan.y)
                        scale(zoom, zoom, pivot = Offset.Zero)
                    }) {
                        bitmap?.let {
                            drawImage(
                                image = it.asImageBitmap(),
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(it.width, it.height),
                                dstOffset = IntOffset(originX.toInt(), originY.toInt()),
                                dstSize = IntSize((review.imageWidth * fit).toInt(), (review.imageHeight * fit).toInt())
                            )
                        }
                        review.words.forEachIndexed { i, w ->
                            val topLeft = Offset(w.left * fit + originX, w.top * fit + originY)
                            val size = Size((w.right - w.left) * fit, (w.bottom - w.top) * fit)
                            val label = labels[i]
                            if (label != null) {
                                drawRect(colourOf(label).copy(alpha = 0.35f), topLeft, size)
                                drawRect(colourOf(label), topLeft, size, style = Stroke(width = 2f / zoom))
                            } else {
                                drawRect(Color.White.copy(alpha = 0.55f), topLeft, size, style = Stroke(width = 1f / zoom))
                            }
                        }
                    }
                }
                val b = bitmap
                if (b != null && Math.abs(b.width / b.height.toFloat() - review.imageWidth / review.imageHeight.toFloat()) > 0.05f) {
                    Text(
                        "Image and text boxes have different shapes: boxes may be off",
                        color = Color.Yellow, style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                    )
                }
            }

            // Label to paint with, and the move/zoom switch
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ReviewLabel.values().forEach { label ->
                    FilterChip(
                        selected = active == label && !moveMode,
                        onClick = { active = label; moveMode = false },
                        label = { Text(label.title) },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(colourOf(label))) }
                    )
                }
                FilterChip(selected = moveMode, onClick = { moveMode = !moveMode }, label = { Text("Move / zoom") })
            }

            // What each field will be
            val texts = ReviewLogic.fieldTexts(review.words, labels.toMap())
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ReviewLabel.values().forEach { label ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(colourOf(label)))
                        val shown = texts[label] ?: if (label in touched) "(cleared)" else when (label) {
                            ReviewLabel.TITLE -> review.base.title
                            ReviewLabel.AMOUNT -> review.base.amount?.toString()
                            ReviewLabel.DATE -> review.base.dateMillis?.let { formatDateLong(it) }
                            ReviewLabel.TIME -> review.base.timeOfDayMs?.let { "%02d:%02d".format(it / 3_600_000L, it / 60_000L % 60) }
                            ReviewLabel.PAYMENT -> review.base.paymentMethod
                            ReviewLabel.NOTE -> review.base.description
                        }?.let { "$it  (not on the image)" } ?: "-"
                        Text("  ${label.title}: $shown", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            labels.keys.filter { labels[it] == label }.forEach { labels.remove(it) }
                            if (label !in touched) touched.add(label)
                            warned = false
                        }) { Text("Clear") }
                    }
                }
            }

            if (problems.isNotEmpty()) {
                Text(problems.joinToString("\n") + "\nTap Next again to continue without them.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Button(onClick = {
                    val applied = ReviewLogic.apply(review.words, labels.toMap(), touched.toSet(), review.base)
                    if (applied.problems.isNotEmpty() && !warned) {
                        problems = applied.problems
                        warned = true
                    } else {
                        onNext(applied.parsed)
                    }
                }) { Text("Next") }
            }
        }
    }
}
