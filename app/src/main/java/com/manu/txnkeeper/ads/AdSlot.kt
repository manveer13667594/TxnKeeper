package com.manu.txnkeeper.ads

/** One ad that can be loaded ahead of time and thrown away. Use it from the main thread only. */
internal interface AdSlot {
    val state: BannerState
    val failures: Int

    /** When the ad arrived (time since the phone started), 0 until then. */
    val loadedAt: Long

    fun load()
    fun destroy()
}
