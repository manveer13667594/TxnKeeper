package com.manu.txnkeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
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
 * What shows under the finger while a swipe from the home screen is in progress: the page it opens
 * (the camera from the left, voice entry from the right), sliding in with the finger. It is the real
 * screen, only switched off (no camera, no microphone), so nothing changes when the swipe finishes
 * and the working page takes over. With [blankCamera] (the phone's camera is in use) the camera side is
 * a plain black page instead.
 */
@Composable
fun SwipePeekPanel(peek: Float, showTips: Boolean, blankCamera: Boolean = false) {
    if (peek == 0f) return
    val camera = peek > 0f
    // A shade over the home screen that deepens as the page arrives
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f * abs(peek)))
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = if (camera) -size.width + peek * size.width else size.width + peek * size.width
            }
    ) {
        // When the phone's own camera is used there is no in-app camera to preview: a plain black page
        // stands in for it, so nothing that looks like our camera appears and then changes into theirs.
        if (camera && blankCamera) Box(Modifier.fillMaxSize().background(Color.Black))
        else PeekPage(camera = camera, showTips = showTips)
    }
}

/** Kept apart so the page is not redrawn from scratch on every movement of the finger. */
@Composable
private fun PeekPage(camera: Boolean, showTips: Boolean) {
    if (camera) {
        CameraScreen(
            onClose = {},
            onPhotoSaved = {},
            onImageReady = {},
            isOpen = false,          // no Back handling, status bar left alone
            enterFinished = false    // the camera is not started and permission is not asked
        )
    } else {
        VoiceScreen(onClose = {}, onHeard = {}, showTips = showTips, preview = true)
    }
}