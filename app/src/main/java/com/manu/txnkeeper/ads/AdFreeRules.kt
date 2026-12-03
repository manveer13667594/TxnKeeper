package com.manu.txnkeeper.ads

/** The rules of the ad-free reward, with no Android code in them, so they can be unit tested. */
object AdFreeRules {
    const val DURATION_MS: Long = AdConfig.AD_FREE_HOURS * 60L * 60 * 1000

    /** Small clock corrections (the phone syncing its time) are not treated as tampering. */
    const val CLOCK_TOLERANCE_MS: Long = 60L * 60 * 1000

    /**
     * Whether a saved reward still counts. All values are wall clock milliseconds.
     * It does not count when it has run out, when it is longer than one reward can be, or when the
     * clock was moved back to before the reward was given or before the app was last used.
     * This catches simple clock changes only; the phone's clock cannot be fully trusted.
     */
    fun isActive(now: Long, grantedAt: Long, until: Long, lastSeen: Long): Boolean =
        until > now &&
                until - grantedAt <= DURATION_MS &&
                now >= grantedAt - CLOCK_TOLERANCE_MS &&
                now >= lastSeen - CLOCK_TOLERANCE_MS
}
