package com.manu.txnkeeper.ads

/** A rectangle on the screen, in pixels. */
data class AdBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Keeps list ads and floating buttons apart. No Android code, so it can be tested on a plain JVM. */
object AdClearRules {

    /** True when [button], with [gap] pixels of room around it, reaches over [ad]. */
    private fun covers(button: AdBox, ad: AdBox, gap: Float): Boolean =
        ad.left < button.right + gap && ad.right > button.left - gap &&
                ad.top < button.bottom + gap && ad.bottom > button.top - gap

    fun isCovered(ad: AdBox, buttons: List<AdBox>, gap: Float): Boolean =
        buttons.any { covers(it, ad, gap) }

    /** How far [ad] has to move up so that no button reaches over it. 0 when it is clear already. */
    fun distanceUpToClear(ad: AdBox, buttons: List<AdBox>, gap: Float): Float {
        var moved = 0f
        // Moving above one button can bring the ad under a taller one, so look again after each move
        repeat(buttons.size) {
            val now = ad.copy(top = ad.top - moved, bottom = ad.bottom - moved)
            val hit = buttons.filter { covers(it, now, gap) }
            if (hit.isEmpty()) return moved
            // 1 pixel extra, because scrolling can stop a fraction short
            moved += hit.maxOf { now.bottom - (it.top - gap) } + 1f
        }
        return moved
    }
}
