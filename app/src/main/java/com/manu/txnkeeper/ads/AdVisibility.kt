package com.manu.txnkeeper.ads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

private const val FIRST_LOAD_DELAY_MS = 600L     // lets a screen finish opening (or a fast scroll pass) first
private const val RETRY_STEP_MS = 30_000L
private const val RETRY_MAX_MS = 120_000L
internal const val UNCOVER_DELAY_MS = 400L       // a page closing over the ad finishes sliding away

/**
 * Whether the ad of this place may be seen now. It is hidden at once; it is shown again only after
 * a short wait (not needed when it starts uncovered).
 *
 * @param covered the ad must not be seen or tapped yet (a floating button is over it, or a screen
 * has only just opened), but it may still load.
 */
@Composable
internal fun rememberAdVisible(slot: AdSlot, wanted: Boolean, covered: Boolean): Boolean {
    val showable = wanted && !covered
    var settled by remember(slot) { mutableStateOf(showable) }
    LaunchedEffect(slot, showable) {
        if (showable && !settled) delay(UNCOVER_DELAY_MS)
        settled = showable
    }
    return showable && settled
}

/** Loads [slot] while it is [wanted]. After a failure it tries again, waiting longer each time. */
@Composable
internal fun LoadWhenWanted(slot: AdSlot, wanted: Boolean) {
    // Coming back to the app tries too
    LaunchedEffect(slot, Ads.ready, wanted, slot.state, Ads.appStarts) {
        if (!Ads.ready || !wanted || slot.state != BannerState.IDLE) return@LaunchedEffect
        val failures = slot.failures
        delay(if (failures == 0) FIRST_LOAD_DELAY_MS else minOf(RETRY_STEP_MS * failures, RETRY_MAX_MS))
        slot.load()
    }
}
