package com.manu.txnkeeper.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Starts advertising: first the consent check (Google's UMP; it shows a form only where the law asks
 * for one), then the Mobile Ads SDK. No ad is requested before [ready] is true.
 *
 * Call everything here from the main thread.
 */
object Ads {
    private val main = Handler(Looper.getMainLooper())
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The SDK is started and ads may be requested. */
    var ready by mutableStateOf(false)
        private set

    /** Some users (for example in the EEA) must be able to change their consent later. */
    var privacyOptionsRequired by mutableStateOf(false)
        private set

    /** Goes up each time the app comes to the front, so a failed start (no internet) is tried again. */
    var appStarts by mutableIntStateOf(0)
        private set

    private var gatheringConsent = false
    private var startingSdk = false

    fun onAppStart() {
        appStarts++
    }

    /** Safe to call again and again: it does nothing once ads are ready. */
    fun start(activity: Activity) {
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        if (!ready && !gatheringConsent) {
            gatheringConsent = true
            consent.requestConsentInfoUpdate(
                activity,
                ConsentRequestParameters.Builder().build(),
                {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                        if (formError != null) Log.w(AdConfig.LOG_TAG, "Consent form: ${formError.message}")
                        onConsentChecked(activity, consent)
                    }
                },
                { error ->
                    Log.w(AdConfig.LOG_TAG, "Consent update failed: ${error.message}")
                    onConsentChecked(activity, consent)
                }
            )
        }
        // The answer from an earlier run can be used right away
        if (consent.canRequestAds()) startSdk(activity.applicationContext)
    }

    private fun onConsentChecked(activity: Activity, consent: ConsentInformation) {
        gatheringConsent = false
        updatePrivacyOptions(consent)
        if (consent.canRequestAds()) {
            startSdk(activity.applicationContext)
        } else {
            Log.w(AdConfig.LOG_TAG, "Ads can't be requested yet (no consent answer)")
        }
    }

    private fun updatePrivacyOptions(consent: ConsentInformation) {
        privacyOptionsRequired = consent.privacyOptionsRequirementStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) Log.w(AdConfig.LOG_TAG, "Privacy options: ${error.message}")
            updatePrivacyOptions(UserMessagingPlatform.getConsentInformation(activity))
        }
    }

    private fun startSdk(context: Context) {
        if (ready || startingSdk) return
        startingSdk = true
        // Google asks for this to run off the main thread
        background.launch {
            try {
                MobileAds.initialize(context, InitializationConfig.Builder(AdConfig.APP_ID).build()) {}
                main.post { ready = true }
            } catch (e: Exception) {
                // The app works without ads; this is tried again the next time it comes to the front
                Log.w(AdConfig.LOG_TAG, "Ad SDK did not start", e)
                main.post { startingSdk = false }
            }
        }
    }
}
