package com.manu.txnkeeper.ads

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize

/** How many list ads are kept at once. The rest are destroyed, however long the list is. */
private const val MAX_KEPT = 3

/** The number of the ad above the transaction count. Numbers from 0 are the ads between days. */
const val TOP_LIST_AD = -1

/** Empty room above and below a list ad, so a tap meant for a row or a day heading misses it. */
private val InlineAdGap = 16.dp

/**
 * Keeps the few list ads used last, so scrolling a little up and down does not load a new ad each
 * time, and a very long list never piles up ad views.
 */
class InlineAdPool internal constructor(private val context: Context) {
    // access order: the one used longest ago comes first
    private val slots = LinkedHashMap<Int, NativeFirstSlot>(8, 0.75f, true)

    private fun create() = NativeFirstSlot(
        context,
        nativeUnitId = AdConfig.LIST_NATIVE_UNIT_ID,
        bannerUnitId = AdConfig.BANNER_UNIT_ID,
        bannerSize = AdSize.BANNER,
        bannerWidth = BannerWidth,
        bannerHeight = BannerHeight
    )

    /** An ad kept for about an hour is too old to show, so that place gets a new one. */
    internal fun slot(number: Int): NativeFirstSlot {
        val kept = slots[number]
        if (kept != null) {
            if (!SavedAdRules.isStale(kept.loadedAt, SystemClock.elapsedRealtime())) return kept
            kept.destroy()
        }
        return create().also { slots[number] = it }
    }

    /**
     * Destroys ads that are off screen until only [MAX_KEPT] between days are left; empty ones go
     * first. The top ad is always kept, so going back to the top does not load a new one each time.
     */
    internal fun trim() {
        while (slots.keys.count { it != TOP_LIST_AD } > MAX_KEPT) {
            val offScreen = slots.entries.filter { it.key != TOP_LIST_AD && it.value.users == 0 }
            val victim = offScreen.firstOrNull { it.value.state == BannerState.IDLE }
                ?: offScreen.firstOrNull()
                ?: return
            val number = victim.key
            val slot = victim.value
            slots.remove(number)
            slot.destroy()
        }
    }

    internal fun clear() {
        slots.values.toList().forEach { it.destroy() }
        slots.clear()
    }
}

/** The ads of one list. All are destroyed when the list goes away, or when [enabled] turns false. */
@Composable
fun rememberInlineAdPool(enabled: Boolean): InlineAdPool {
    val context = LocalContext.current
    val pool = remember(context) { InlineAdPool(context) }
    DisposableEffect(pool) { onDispose { pool.clear() } }
    LaunchedEffect(pool, enabled) { if (!enabled) pool.clear() }
    return pool
}

/**
 * An ad inside the list, 320x50: a native ad, or a banner when there is none. Its space is always
 * the same height, loaded or not.
 *
 * @param number which list ad this is: [TOP_LIST_AD], or counted from the top (0, 1, 2 ...)
 * @param hidden the space stays but the ad can't be seen or tapped (rows selected, page covered ...)
 */
@Composable
fun InlineAd(pool: InlineAdPool, clearance: AdClearance, number: Int, hidden: Boolean) {
    // Where the banner is on screen, also the part scrolled out of sight. Unknown until first placed.
    var place by remember(number) { mutableStateOf<AdBox?>(null) }
    val underButton by remember(clearance, number) {
        derivedStateOf { place?.let { clearance.isCovered(it) } ?: true }
    }
    DisposableEffect(clearance, number) { onDispose { clearance.removed(number) } }

    // Looked up again when the app comes back to the front, in case the ad got too old meanwhile
    val slot = remember(pool, number, Ads.appStarts) { pool.slot(number) }
    DisposableEffect(slot) {
        slot.users++
        onDispose { slot.users-- }
    }
    // Runs after every ad now on screen has been counted
    LaunchedEffect(slot) { pool.trim() }

    val bannerWidthPx = with(LocalDensity.current) { BannerWidth.toPx() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // A sideways swipe that starts here must not open the camera or voice entry
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume() } }
            .padding(vertical = InlineAdGap)
            .height(BannerHeight)
            .onGloballyPositioned {
                // Only the banner's own width, not the empty sides, so a button beside it is fine
                val at = it.positionInRoot()
                val width = minOf(it.size.width.toFloat(), bannerWidthPx)
                val left = at.x + (it.size.width - width) / 2f
                val box = AdBox(left, at.y, left + width, at.y + it.size.height)
                place = box
                clearance.placed(number, box)
            }
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center
    ) {
        LoadWhenWanted(slot, wanted = !hidden)
        NativeFirstContent(slot, wanted = !hidden, covered = underButton) { ad, visible ->
            NativeAdCard(slot.native, ad, AdCardKind.SMALL, visible, Modifier.size(BannerWidth, BannerHeight))
        }
    }
}
