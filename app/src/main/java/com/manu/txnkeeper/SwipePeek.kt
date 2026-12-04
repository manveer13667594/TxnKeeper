package com.manu.txnkeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max

/**
 * A horizontal swipe that follows the finger, like the predictive back gesture: [onDrag] reports how
 * far the finger has gone as a share of the width (-1..1, positive = to the right), and [onRelease]
 * says what to do when it lets go: 1 = open what the right swipe shows, -1 = the left swipe, 0 = it
 * was not far enough, so go back.
 *
 * Vertical scrolling is not affected. [enabled] = false turns the gesture off.
 */
@Composable
fun Modifier.swipePeek(
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onRelease: (direction: Int) -> Unit
): Modifier {
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragCancel = { total = 0f; release(0) },
            onDragEnd = {
                val limit = max(100.dp.toPx(), size.width * 0.3f)
                val direction = if (abs(total) > limit) (if (total > 0) 1 else -1) else 0
                total = 0f
                release(direction)
            },
            onHorizontalDrag = { _, amount ->
                total += amount
                drag((total / size.width).coerceIn(-1f, 1f))
            }
        )
    }
}

/**
 * What shows under the finger while a swipe from the home screen is in progress: a panel of the page
 * it opens (the camera from the left, voice entry from the right), sliding in with the finger.
 * [peek] is what [swipePeek] reports. The real page takes over, with no animation of its own, once
 * the swipe is finished.
 */
@Composable
fun SwipePeekPanel(peek: Float) {
    if (peek == 0f) return
    val camera = peek > 0f
    val shown = abs(peek)
    // A shade over the home screen that deepens as the page arrives
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f * shown))
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = if (camera) -size.width + peek * size.width else size.width + peek * size.width
            }
            .background(if (camera) Color.Black else MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (camera) {
                Icon(AppIcons.CameraAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("Scan receipt", color = Color.White, style = MaterialTheme.typography.titleMedium)
            } else {
                Icon(
                    Icons.Default.Mic, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text("Add by voice", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
