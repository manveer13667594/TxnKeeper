package com.manu.txnkeeper.ads

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The "no ads for a day" reward, saved on the phone (no account needed). Uninstalling the app or
 * clearing its data removes it.
 *
 * [until] is a Compose state, so the ads and their space go away as soon as the reward is given. It is
 * checked again only in [refresh] (when the app is opened or comes back), never on a timer, so a
 * banner can't appear under your finger while you are using the app.
 */
object AdFreePass {
    private const val PREFS = "txnkeeper_ads"
    private const val KEY_GRANTED_AT = "ad_free_granted_at"
    private const val KEY_UNTIL = "ad_free_until"
    private const val KEY_LAST_SEEN = "ad_free_last_seen"

    private var prefs: SharedPreferences? = null

    /** When the ad-free time ends, or null when ads are shown. */
    var until by mutableStateOf<Long?>(null)
        private set

    val isActive: Boolean get() = until != null

    /** Call before the first screen is drawn. */
    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
        refresh()
    }

    /** Checks the saved reward against the clock and removes it when it no longer counts. */
    fun refresh(now: Long = System.currentTimeMillis()) {
        val saved = prefs ?: return
        val end = saved.getLong(KEY_UNTIL, 0L)
        if (end == 0L) {
            until = null
            return
        }
        val lastSeen = saved.getLong(KEY_LAST_SEEN, 0L)
        if (AdFreeRules.isActive(now, saved.getLong(KEY_GRANTED_AT, 0L), end, lastSeen)) {
            saved.edit().putLong(KEY_LAST_SEEN, maxOf(lastSeen, now)).apply()
            until = end
        } else {
            clear()
        }
    }

    /** The rewarded ad was watched. It starts from now; time is not added on top of time left. */
    fun grant(now: Long = System.currentTimeMillis()) {
        val end = now + AdFreeRules.DURATION_MS
        prefs?.edit()
            ?.putLong(KEY_GRANTED_AT, now)
            ?.putLong(KEY_UNTIL, end)
            ?.putLong(KEY_LAST_SEEN, now)
            ?.apply()
        until = end
    }

    /** Removes the reward (when it runs out, and the debug build's button). */
    fun clear() {
        prefs?.edit()?.remove(KEY_GRANTED_AT)?.remove(KEY_UNTIL)?.remove(KEY_LAST_SEEN)?.apply()
        until = null
    }
}
