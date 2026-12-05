package com.manu.txnkeeper

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.core.net.toUri
import com.google.android.play.core.review.ReviewManagerFactory

// The release package, written out: debug builds add ".debug" to theirs, and that is not on Play.
private const val APP_PACKAGE = "com.manu.txnkeeper"
private const val PLAY_STORE_APP = "com.android.vending"

// Play shows its review pop-up only now and then. When it is skipped, the call returns almost at once;
// a pop-up that was really shown takes the person longer than this to answer.
private const val SKIPPED_WITHIN_MS = 1200L

/**
 * Review app: shows Google's in-app review pop-up. When it cannot be shown (not installed from Play,
 * no Play services, or Google's limit on how often it appears is used up), it opens TxnKeeper's page in
 * the Play Store instead (in the browser on a phone without the Play Store).
 *
 * [onDone] runs once the pop-up is closed or the Play Store has been opened.
 */
fun reviewApp(context: Context, onDone: () -> Unit = {}) {
    val activity = context.findActivity()
    if (activity == null) {
        openStorePage(context)
        onDone()
        return
    }
    val manager = ReviewManagerFactory.create(activity)
    val requested = manager.requestReviewFlow()
    requested.addOnCompleteListener { request ->
        if (!request.isSuccessful) {
            openStorePage(activity)
            onDone()
            return@addOnCompleteListener
        }
        val startedAt = SystemClock.elapsedRealtime()
        manager.launchReviewFlow(activity, request.result).addOnCompleteListener {
            if (SystemClock.elapsedRealtime() - startedAt < SKIPPED_WITHIN_MS) openStorePage(activity)
            onDone()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun openStorePage(context: Context) {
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
