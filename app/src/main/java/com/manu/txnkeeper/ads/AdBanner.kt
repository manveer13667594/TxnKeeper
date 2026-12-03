package com.manu.txnkeeper.ads

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

// The standard banner (AdSize.BANNER). Its size is always the same, so the space can be kept for it.
internal val BannerWidth = 320.dp
val BannerHeight = 50.dp

/** Lets the banner reach into a page's side margins, so it also fits on narrow phones. */
fun Modifier.bleed(side: Dp): Modifier = layout { measurable, constraints ->
    val extra = side.roundToPx() * 2
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-side.roundToPx(), 0) }
}

/**
 * A banner in a space that is always [BannerHeight] tall, whether the ad has loaded, failed or the
 * phone is offline, so nothing moves when it appears. The empty space does nothing when tapped.
 *
 * @param hidden another page covers the banner, or it should not be shown now. The ad view is then
 * made invisible, so it can't be tapped through that page. It is not loaded while hidden.
 * @param collapsed give up the space too (only for when the keyboard is open).
 */
@Composable
fun AdBanner(
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    collapsed: Boolean = false
) {
    val context = LocalContext.current
    val slot = remember(context) { BannerSlot(context) }
    DisposableEffect(slot) { onDispose { slot.destroy() } }

    // On a screen too narrow for the whole banner it is not loaded: an ad must never be cut off
    var fits by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(if (collapsed) 0.dp else BannerHeight)
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center
    ) {
        val wideEnough = maxWidth >= BannerWidth
        SideEffect { fits = wideEnough }
        BannerContent(slot, wanted = !hidden && !collapsed && fits)
    }
}

/**
 * Loads the ad of [slot] when it is [wanted] (unless something else does the loading: [loads] false)
 * and puts its view here. Shared by all banners.
 */
@Composable
internal fun BannerContent(slot: BannerSlot, wanted: Boolean, covered: Boolean = false, loads: Boolean = true) {
    val visible = rememberAdVisible(slot, wanted, covered)
    // Once an ad has loaded, the SDK refreshes it (as set for the ad unit in AdMob)
    if (loads) LoadWhenWanted(slot, wanted)

    // The ad view sits inside a holder of our own, because a list ad's view outlives its place in the list
    val holder = remember(slot) { arrayOfNulls<FrameLayout>(1) }
    DisposableEffect(slot) {
        onDispose {
            val mine = holder[0]
            if (mine != null && slot.view.parent === mine) mine.removeView(slot.view)
        }
    }
    androidx.compose.runtime.key(slot) {
        AndroidView(
            factory = { FrameLayout(it) },
            modifier = Modifier.size(slot.width, slot.height),
            update = { container ->
                holder[0] = container
                if (slot.view.parent !== container) {
                    (slot.view.parent as? ViewGroup)?.removeView(slot.view)
                    container.addView(slot.view)
                }
                slot.view.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            }
        )
    }
}
