package com.manu.txnkeeper.ads

/** The rules for the ad on the screen shown after saving. Plain Kotlin, so tests can check them. */
object SavedAdRules {
    /** The height kept for the ad: the native card. A banner standing in for it is shorter. */
    const val HEIGHT_DP = 144

    /** The screen must be at least this big (dp) to hold the whole ad well away from the buttons. */
    const val MIN_SCREEN_WIDTH_DP = 320f
    const val MIN_SCREEN_HEIGHT_DP = 560f

    /**
     * The ad stays invisible this long after the screen opens, so a second tap meant for "Save"
     * can't land on it. It can already be loaded by then.
     */
    const val HOLD_MS = 500L

    /** A loaded ad that was never shown is thrown away after this long. */
    private const val MAX_AGE_MS = 55L * 60 * 1000

    fun fits(widthDp: Float, heightDp: Float): Boolean =
        widthDp >= MIN_SCREEN_WIDTH_DP && heightDp >= MIN_SCREEN_HEIGHT_DP

    fun isStale(loadedAt: Long, now: Long): Boolean = loadedAt > 0 && now - loadedAt >= MAX_AGE_MS
}
