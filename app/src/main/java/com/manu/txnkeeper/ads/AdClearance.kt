package com.manu.txnkeeper.ads

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * After a fast scroll down, the list moves a little further if it stopped with an ad under a floating
 * button. Set to false to never move the list (the covered ad then just stays invisible).
 */
private const val NUDGE_AFTER_FAST_SCROLL = true

/**
 * true = a list ad that has a floating button over it is hidden until it is clear again.
 * false = ads are always shown; only the nudge above keeps them clear after a fast scroll.
 */
private const val HIDE_AD_UNDER_BUTTON = false

/** A flick at least this fast (dp per second) counts as a fast scroll. Raise it to nudge less often. */
private val FastFlingSpeed = 1500.dp

/** Room kept between a list ad and a floating button. */
private val ButtonGap = 8.dp

/** Lets the list come to rest before looking at where the ads ended up. */
private const val SETTLE_MS = 120L

/** Knows where the floating buttons and the list ads are, so a button is never on top of a visible ad. */
class AdClearance internal constructor(private val gapPx: Float, private val fastSpeedPx: Float) {
    /** Where the buttons are now; null while a button is not shown. */
    var addButton by mutableStateOf<AdBox?>(null)
    var topButton by mutableStateOf<AdBox?>(null)

    private val ads = HashMap<Int, AdBox>()
    private var fastScrollDown = false

    private fun buttons() = listOfNotNull(addButton, topButton)

    internal fun isCovered(ad: AdBox): Boolean =
        HIDE_AD_UNDER_BUTTON && AdClearRules.isCovered(ad, buttons(), gapPx)

    internal fun placed(number: Int, ad: AdBox) {
        ads[number] = ad
    }

    internal fun removed(number: Int) {
        ads.remove(number)
    }

    /** Put on the scrolling list: notes how fast the finger was moving when it let go. */
    val flingWatcher: NestedScrollConnection = object : NestedScrollConnection {
        override suspend fun onPreFling(available: Velocity): Velocity {
            // A negative speed is a flick upwards, which scrolls further down the list
            fastScrollDown = available.y <= -fastSpeedPx
            return Velocity.Zero      // takes nothing: the list flings as usual
        }
    }

    /**
     * Put around the whole list screen. Any new touch (to stop the list, to tap something, to hold
     * the scroll bar) means the list must not be moved for the user any more.
     */
    val touchWatcher: Modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            fastScrollDown = false
        }
    }

    /** True once after a fast scroll down that nothing interrupted. */
    private fun takeFastScroll(): Boolean = fastScrollDown.also { fastScrollDown = false }

    internal suspend fun nudgeWhenStopped(listState: LazyListState, adsShown: () -> Boolean) {
        kotlinx.coroutines.coroutineScope {
            snapshotFlow { listState.isScrollInProgress }
                .filter { !it }
                .collect {
                    delay(SETTLE_MS)
                    if (listState.isScrollInProgress || !takeFastScroll()) return@collect
                    if (!NUDGE_AFTER_FAST_SCROLL || !adsShown()) return@collect
                    val distance = ads.values.maxOfOrNull {
                        AdClearRules.distanceUpToClear(it, buttons(), gapPx)
                    } ?: 0f
                    // Its own job: a touch cancels the movement without ending this watcher
                    if (distance > 0f) launch { listState.animateScrollBy(distance) }
                }
        }
    }
}

/**
 * @param adsShown false while the list ads can't be seen anyway (page covered, rows selected ...):
 * the list is not moved then.
 */
@Composable
fun rememberAdClearance(listState: LazyListState, adsShown: Boolean): AdClearance {
    val density = LocalDensity.current
    val clearance = remember(density) {
        with(density) { AdClearance(ButtonGap.toPx(), FastFlingSpeed.toPx()) }
    }
    val shownNow by rememberUpdatedState(adsShown)
    LaunchedEffect(clearance, listState) { clearance.nudgeWhenStopped(listState) { shownNow } }
    return clearance
}
