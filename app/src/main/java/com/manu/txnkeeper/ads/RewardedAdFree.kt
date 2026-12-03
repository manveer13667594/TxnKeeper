package com.manu.txnkeeper.ads

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.rewarded.OnUserEarnedRewardListener
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardItem
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAd
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback

/**
 * The rewarded video that removes ads. It is loaded when the "Remove ads" card is on screen and shown
 * only when the user taps the button. The reward is given only when the SDK says it was earned.
 *
 * Call [load] and [show] from the main thread, and only when [Ads.ready].
 */
object RewardedAdFree {
    enum class State { IDLE, LOADING, READY, SHOWING, FAILED }

    /** A loaded ad is only good for about an hour. */
    private const val MAX_AGE_MS = 55L * 60 * 1000

    private val main = Handler(Looper.getMainLooper())

    var state by mutableStateOf(State.IDLE)
        private set

    private var ad: RewardedAd? = null
    private var loadedAt = 0L

    private fun isFresh() = ad != null && SystemClock.elapsedRealtime() - loadedAt < MAX_AGE_MS

    fun load() {
        if (state == State.LOADING || state == State.SHOWING) return
        if (state == State.READY && isFresh()) return
        ad = null
        state = State.LOADING
        RewardedAd.load(
            AdRequest.Builder(AdConfig.REWARDED_UNIT_ID).build(),
            object : AdLoadCallback<RewardedAd> {
                // These arrive on a background thread
                override fun onAdLoaded(ad: RewardedAd) {
                    main.post {
                        this@RewardedAdFree.ad = ad
                        loadedAt = SystemClock.elapsedRealtime()
                        state = State.READY
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(AdConfig.LOG_TAG, "Rewarded ad did not load: $adError")
                    main.post { state = State.FAILED }
                }
            }
        )
    }

    fun show(activity: Activity) {
        val current = ad
        if (state != State.READY || current == null || !isFresh()) {
            load()
            return
        }
        // An ad can be shown once only
        ad = null
        state = State.SHOWING
        current.adEventCallback = object : RewardedAdEventCallback {
            override fun onAdDismissedFullScreenContent() {
                main.post { state = State.IDLE }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                Log.w(AdConfig.LOG_TAG, "Rewarded ad did not show: $fullScreenContentError")
                main.post { state = State.FAILED }
            }
        }
        current.show(
            activity,
            object : OnUserEarnedRewardListener {
                override fun onUserEarnedReward(reward: RewardItem) {
                    main.post { AdFreePass.grant() }
                }
            }
        )
    }
}
