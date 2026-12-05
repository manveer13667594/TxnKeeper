package com.manu.txnkeeper.ads

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.manu.manudesignsystem.components.ManuButton
import com.manu.manudesignsystem.components.ManuCard
import com.manu.manudesignsystem.components.ManuTextButton
import com.manu.txnkeeper.DebugMode
import com.manu.txnkeeper.formatDateLong
import com.manu.txnkeeper.formatTime

/** The "Remove ads" card on the Settings page: watch one video, no ads for a day. */
@Composable
fun RemoveAdsCard() {
    val activity = LocalActivity.current
    val until = AdFreePass.until
    val hours = AdConfig.AD_FREE_HOURS

    // Have an ad ready by the time the button is tapped. A failed one waits for "Try again".
    LaunchedEffect(Ads.ready, until, RewardedAdFree.state) {
        if (Ads.ready && until == null && RewardedAdFree.state == RewardedAdFree.State.IDLE) {
            RewardedAdFree.load()
        }
    }

    ManuCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    Icons.Default.Block,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (until == null) "Remove ads" else "Ads removed",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (until != null) {
                Text(
                    text = "Ad-free until ${formatDateLong(until)}, ${formatTime(until)}.",
                    style = MaterialTheme.typography.bodyMedium
                )
                // Debug builds only: end the reward now, to test the ads coming back
                if (DebugMode.on) {
                    ManuTextButton(onClick = { AdFreePass.clear() }) { Text("End ad-free time (debug)") }
                }
            } else {
                Text(
                    text = "Watch a video ad to remove ads for $hours hours. " +
                            "You get the reward only if you watch until it is earned.",
                    style = MaterialTheme.typography.bodyMedium
                )
                val state = RewardedAdFree.state
                val failed = Ads.ready && state == RewardedAdFree.State.FAILED
                if (failed) {
                    Text(
                        text = "No ad is available right now. Check your internet and try again later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ManuButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !Ads.ready || state == RewardedAdFree.State.READY || failed,
                    onClick = {
                        activity?.let { host ->
                            when {
                                !Ads.ready -> Ads.start(host)
                                state == RewardedAdFree.State.READY -> RewardedAdFree.show(host)
                                else -> RewardedAdFree.load()
                            }
                        }
                    }
                ) {
                    Text(
                        when {
                            !Ads.ready -> "Ads not ready · Try again"
                            failed -> "Try again"
                            state == RewardedAdFree.State.READY -> "Watch ad"
                            else -> "Loading ad…"
                        }
                    )
                }
            }

            if (Ads.privacyOptionsRequired) {
                ManuTextButton(onClick = { activity?.let { Ads.showPrivacyOptions(it) } }) {
                    Text("Ad privacy choices")
                }
            }
        }
    }
}
