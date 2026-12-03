package com.manu.txnkeeper.ads

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import kotlinx.coroutines.delay

private const val RETRY_ON_SCREEN_MS = 5_000L

/**
 * Keeps the next ad for the "saved" screen loaded ahead of time, so it is there as soon as the
 * screen appears. One ad at a time; it counts as shown only if it is really seen. Use it from the
 * main thread only.
 *
 * It is a native ad (a video or a picture: AdMob decides in that one request), or a 320x100 banner
 * when there is no native ad.
 */
class SavedAdHolder(private val context: Context) {
    private var next: NativeFirstSlot? = null

    private fun create() = NativeFirstSlot(
        context,
        nativeUnitId = AdConfig.SAVED_NATIVE_UNIT_ID,
        bannerUnitId = AdConfig.SAVED_BANNER_UNIT_ID,
        bannerSize = AdSize.LARGE_BANNER,
        bannerWidth = 320.dp,
        bannerHeight = 100.dp
    )

    private fun dropIfStale() {
        val slot = next ?: return
        if (SavedAdRules.isStale(slot.loadedAt, SystemClock.elapsedRealtime())) release()
    }

    /** Loads the next ad, if one isn't ready or on its way. Call only when [Ads.ready]. */
    fun prepare() {
        dropIfStale()
        (next ?: create().also { next = it }).load()
    }

    /** The ad for a screen that is opening. The caller destroys it when that screen is gone. */
    internal fun take(): NativeFirstSlot {
        dropIfStale()
        // One that failed is not worth keeping: start a fresh one
        if (next?.let { it.state == BannerState.IDLE && it.failures > 0 } == true) release()
        val slot = next ?: create()
        next = null
        Log.d(AdConfig.LOG_TAG, "Saved screen opened, its ad is ${slot.state}")
        return slot
    }

    fun release() {
        next?.destroy()
        next = null
    }
}

@Composable
fun rememberSavedAdHolder(): SavedAdHolder {
    val context = LocalContext.current
    val holder = remember(context) { SavedAdHolder(context) }
    DisposableEffect(holder) { onDispose { holder.release() } }
    return holder
}

/**
 * The ad's place on the "saved" screen. It is always the same height, so nothing moves when the ad
 * arrives, and it is blank (and does nothing when tapped) until then.
 *
 * @param wanted false once the screen is closing.
 */
@Composable
fun SavedAdSpace(holder: SavedAdHolder, wanted: Boolean, modifier: Modifier = Modifier) {
    val slot = remember(holder) { holder.take() }
    DisposableEffect(slot) { onDispose { slot.destroy() } }

    // Not loaded ahead of time: load it now. After a failure, one more try if the screen is still open.
    LaunchedEffect(slot, Ads.ready, slot.state, wanted) {
        if (!Ads.ready || !wanted || slot.state != BannerState.IDLE || slot.failures > 1) return@LaunchedEffect
        if (slot.failures > 0) delay(RETRY_ON_SCREEN_MS)
        slot.load()
    }

    // The ad waits a short moment of its own before it appears (rememberAdVisible), which counts too
    var holding by remember(slot) { mutableStateOf(true) }
    LaunchedEffect(slot) {
        delay(maxOf(0L, SavedAdRules.HOLD_MS - UNCOVER_DELAY_MS))
        holding = false
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(SavedAdRules.HEIGHT_DP.dp),
        contentAlignment = Alignment.Center
    ) {
        NativeFirstContent(slot, wanted = wanted, covered = holding) { ad, visible ->
            NativeAdCard(
                slot.native,
                ad,
                AdCardKind.MEDIA,
                visible,
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .widthIn(max = 380.dp)
                    .fillMaxSize()
            )
        }
    }
}
