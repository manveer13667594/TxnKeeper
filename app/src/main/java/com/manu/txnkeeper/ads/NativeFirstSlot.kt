package com.manu.txnkeeper.ads

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd

/**
 * One ad place that prefers a native ad. When no native ad can be had, an ordinary banner is
 * fetched for the same place right away. If that fails too, a later try starts with native again.
 * Use it from the main thread only.
 */
internal class NativeFirstSlot(
    private val context: Context,
    nativeUnitId: String,
    private val bannerUnitId: String,
    private val bannerSize: AdSize,
    private val bannerWidth: Dp,
    private val bannerHeight: Dp
) : AdSlot {
    private var destroyed = false
    val native = NativeSlot(nativeUnitId, onFailed = ::fallBackToBanner)

    /** The banner standing in for the native ad, or null while native is in use. */
    var banner by mutableStateOf<BannerSlot?>(null)
        private set

    override val state: BannerState get() = banner?.state ?: native.state

    /** How many times neither kind could be had. */
    override var failures by mutableIntStateOf(0)
        private set

    override val loadedAt: Long get() = banner?.loadedAt ?: native.loadedAt

    /** How many places on screen are showing this slot now (list ads only). */
    var users = 0

    private fun fallBackToBanner() {
        if (destroyed) return
        banner = BannerSlot(context, bannerUnitId, bannerSize, bannerWidth, bannerHeight, onFailed = { failures++ })
            .also { it.load() }
    }

    override fun load() {
        if (destroyed || state != BannerState.IDLE) return
        // Both failed last time: start again with native
        banner?.destroy()
        banner = null
        native.load()
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        native.destroy()
        banner?.destroy()
        banner = null
    }
}

/**
 * Puts whatever [slot] has here: its native ad, laid out by [nativeAd], or the banner standing in
 * for it. It does not load anything; see [LoadWhenWanted].
 */
@Composable
internal fun NativeFirstContent(
    slot: NativeFirstSlot,
    wanted: Boolean,
    covered: Boolean,
    nativeAd: @Composable (ad: NativeAd, visible: Boolean) -> Unit
) {
    val visible = rememberAdVisible(slot, wanted, covered)
    val banner = slot.banner
    if (banner != null) {
        BannerContent(banner, wanted = wanted, covered = covered, loads = false)
    } else {
        slot.native.ad?.let { nativeAd(it, visible) }
    }
}
