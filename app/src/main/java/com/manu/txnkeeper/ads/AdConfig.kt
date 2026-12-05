package com.manu.txnkeeper.ads

import com.manu.txnkeeper.BuildConfig

/**
 * Ad settings in one place. The AdMob IDs themselves are in app/build.gradle.kts (the "AdMob IDs"
 * block), because the manifest needs the app ID too. Right now they are Google's TEST IDs.
 */
object AdConfig {
    const val APP_ID: String = BuildConfig.ADMOB_APP_ID
    const val BANNER_UNIT_ID: String = BuildConfig.ADMOB_BANNER_ID
    /** The 320x50 native ads in the transaction list ([BANNER_UNIT_ID] stands in when there is none). */
    const val LIST_NATIVE_UNIT_ID: String = BuildConfig.ADMOB_LIST_NATIVE_ID

    // The ad on the screen shown after saving: native, or this 320x100 banner when there is none
    const val SAVED_NATIVE_UNIT_ID: String = BuildConfig.ADMOB_SAVED_NATIVE_ID
    const val SAVED_BANNER_UNIT_ID: String = BuildConfig.ADMOB_SAVED_BANNER_ID

    const val REWARDED_UNIT_ID: String = BuildConfig.ADMOB_REWARDED_ID

    /** How long one watched rewarded ad removes the ads for. The texts in the app follow this number. */
    const val AD_FREE_HOURS = 24

    const val LOG_TAG = "TxnAds"
}
