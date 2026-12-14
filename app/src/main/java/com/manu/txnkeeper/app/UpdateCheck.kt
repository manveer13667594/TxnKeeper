package com.manu.txnkeeper

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

enum class UpdateStatus { CHECKING, AVAILABLE, UP_TO_DATE, UNKNOWN }

/** What the Profile page shows about updates: [status], the installed [current] version, the new one, and what a tap does. */
class UpdateState(
    val status: UpdateStatus,
    val current: String,
    val available: String?,
    val onClick: () -> Unit
)

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Asks Google Play whether a newer version is ready. This only works for an app installed from Google Play
 * (also from a closed test); a copy run from Android Studio gets no answer, and then a tap opens the Play
 * Store page instead. Tapping when an update is ready starts Google's own update screen.
 */
@Composable
fun rememberUpdateState(): UpdateState {
    val context = LocalContext.current
    val current = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    var status by remember { mutableStateOf(UpdateStatus.CHECKING) }
    var available by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<com.google.android.play.core.appupdate.AppUpdateInfo?>(null) }
    val manager = remember { runCatching { AppUpdateManagerFactory.create(context.applicationContext) }.getOrNull() }

    DisposableEffect(manager) {
        if (manager == null) {
            status = UpdateStatus.UNKNOWN
        } else {
            runCatching {
                manager.appUpdateInfo
                    .addOnSuccessListener { found ->
                        val ready = found.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE ||
                                found.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
                        info = found
                        available = if (ready) found.availableVersionCode().toString() else null
                        status = if (ready) UpdateStatus.AVAILABLE else UpdateStatus.UP_TO_DATE
                    }
                    .addOnFailureListener { status = UpdateStatus.UNKNOWN }
            }.onFailure { status = UpdateStatus.UNKNOWN }
        }
        onDispose { }
    }

    // Opens this app's page in Google Play: the Play app first, then any store app, then the website.
    // A debug copy has the id "...debug", which is not on Play, so the real id is used.
    val openPlayStore: () -> Unit = {
        val id = context.packageName.removeSuffix(".debug")
        val page = Uri.parse("market://details?id=$id")
        val attempts = listOf(
            Intent(Intent.ACTION_VIEW, page).setPackage("com.android.vending"),
            Intent(Intent.ACTION_VIEW, page),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))
        )
        val opened = attempts.any {
            try {
                context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: ActivityNotFoundException) {
                false
            }
        }
        if (!opened) Toast.makeText(context, "Couldn't open Google Play.", Toast.LENGTH_SHORT).show()
    }
    val onClick: () -> Unit = {
        val found = info
        val activity = context.findActivity()
        if (status == UpdateStatus.AVAILABLE && found != null && activity != null &&
            found.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) && manager != null
        ) {
            runCatching {
                manager.startUpdateFlow(found, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build())
            }.onFailure { openPlayStore() }
        } else {
            openPlayStore()
        }
    }
    return UpdateState(status, current, available, onClick)
}