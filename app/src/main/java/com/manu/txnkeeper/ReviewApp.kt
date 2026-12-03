package com.manu.txnkeeper

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri

// The release package, written out: debug builds add ".debug" to theirs, and that is not on Play.
private const val APP_PACKAGE = "com.manu.txnkeeper"
private const val PLAY_STORE_APP = "com.android.vending"

/**
 * Opens TxnKeeper's page in the Play Store app, where a review can be written (in the browser on a
 * phone without the Play Store).
 *
 * Google says a button must not start its in-app review pop-up: the pop-up has a limit on how often
 * it appears, so the button could do nothing.
 * https://developer.android.com/guide/playcore/in-app-review
 */
fun reviewApp(context: Context) {
    val store = Intent(Intent.ACTION_VIEW, "market://details?id=$APP_PACKAGE".toUri())
        .setPackage(PLAY_STORE_APP)
    val web = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$APP_PACKAGE".toUri())
    for (intent in listOf(store, web)) {
        try {
            context.startActivity(intent)
            return
        } catch (e: ActivityNotFoundException) {
            // Try the next way
        }
    }
    Toast.makeText(context, "Couldn't open the Play Store.", Toast.LENGTH_SHORT).show()
}
