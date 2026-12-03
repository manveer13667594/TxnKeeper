package com.manu.txnkeeper.ads

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.VideoOptions
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView

/**
 * One native ad: its parts (picture or video, texts, button), which the app lays out itself
 * (NativeAdCard.kt). Use it from the main thread only.
 */
internal class NativeSlot(
    private val unitId: String,
    private val onFailed: () -> Unit = {}
) : AdSlot {
    private val main = Handler(Looper.getMainLooper())
    private var destroyed = false

    var ad by mutableStateOf<NativeAd?>(null)
        private set
    override var state by mutableStateOf(BannerState.IDLE)
        private set
    override var failures by mutableIntStateOf(0)
        private set
    override var loadedAt = 0L
        private set

    private var cardView: NativeAdView? = null
    private var cardKey: Any? = null

    /** The finished card of this ad, built once (and again if [key], its colours, changes). */
    fun card(key: Any, build: () -> NativeAdView): NativeAdView {
        cardView?.takeIf { cardKey == key }?.let { return it }
        removeCard()
        return build().also {
            cardView = it
            cardKey = key
        }
    }

    private fun removeCard() {
        cardView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        cardView = null
    }

    override fun load() {
        if (destroyed || state != BannerState.IDLE) return
        state = BannerState.LOADING
        val startedAt = SystemClock.elapsedRealtime()
        val request = NativeAdRequest.Builder(unitId, listOf(NativeAd.NativeAdType.NATIVE))
            .setVideoOptions(VideoOptions.Builder().setStartMuted(true).build())
            .build()
        NativeAdLoader.load(
            request,
            object : NativeAdLoaderCallback {
                // These arrive on a background thread
                override fun onNativeAdLoaded(nativeAd: NativeAd) {
                    main.post {
                        if (destroyed) {
                            nativeAd.destroy()
                        } else {
                            Log.d(AdConfig.LOG_TAG, "Native ad loaded in ${SystemClock.elapsedRealtime() - startedAt} ms")
                            ad = nativeAd
                            loadedAt = SystemClock.elapsedRealtime()
                            state = BannerState.LOADED
                        }
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(AdConfig.LOG_TAG, "Native ad did not load: $adError")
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
        removeCard()
        ad?.destroy()
        ad = null
    }
}
