package com.manu.txnkeeper.ads

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError

internal enum class BannerState { IDLE, LOADING, LOADED }

/** One banner ad view and how far its loading has got. Use it from the main thread only. */
internal class BannerSlot(
    context: Context,
    private val unitId: String = AdConfig.BANNER_UNIT_ID,
    private val adSize: AdSize = AdSize.BANNER,
    /** The space the ad needs on screen. */
    val width: Dp = BannerWidth,
    val height: Dp = BannerHeight,
    private val onFailed: () -> Unit = {}
) : AdSlot {
    override var loadedAt = 0L
        private set

    val view = AdView(context)
    private val main = Handler(Looper.getMainLooper())
    private var destroyed = false

    override var state by mutableStateOf(BannerState.IDLE)
        private set
    override var failures by mutableIntStateOf(0)
        private set

    override fun load() {
        if (destroyed || state != BannerState.IDLE) return
        state = BannerState.LOADING
        val startedAt = SystemClock.elapsedRealtime()
        view.loadAd(
            BannerAdRequest.Builder(unitId, adSize).build(),
            object : AdLoadCallback<BannerAd> {
                // These arrive on a background thread
                override fun onAdLoaded(ad: BannerAd) {
                    main.post {
                        loadedAt = SystemClock.elapsedRealtime()
                        Log.d(AdConfig.LOG_TAG, "Banner loaded in ${loadedAt - startedAt} ms")
                        state = BannerState.LOADED
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(AdConfig.LOG_TAG, "Banner did not load: $adError")
                    main.post {
                        if (!destroyed) {
                            failures++
                            state = BannerState.IDLE
                            onFailed()
                        }
                    }
                }
            }
        )
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }
}
