package com.manu.txnkeeper

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.manu.manudesignsystem.components.ManuButton
import com.manu.manudesignsystem.components.ManuOutlineButton
import com.manu.txnkeeper.ads.SavedAdHolder
import com.manu.txnkeeper.ads.SavedAdRules
import com.manu.txnkeeper.ads.SavedAdSpace
import com.manu.txnkeeper.data.local.TransactionEntity
import com.manu.txnkeeper.ui.theme.ExpenseColor
import com.manu.txnkeeper.ui.theme.IncomeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One saved transaction with the names that go with it. */
data class SavedEntry(
    val transaction: TransactionEntity,
    val accountName: String = "",
    val currency: String = DEFAULT_CURRENCY,
    val tagNames: List<String> = emptyList(),
    val itemNames: List<String> = emptyList()
)

/** What was just saved, as the "saved" screen shows it. */
data class SavedSummary(
    /** Different for every save, so the screen starts again from the beginning. */
    val id: Long,
    /** One entry, or all of them when several were saved in one go. */
    val entries: List<SavedEntry>,
    /** False in ad-free time. */
    val showAd: Boolean
)

/**
 * An entry saved with "Save & next", kept until the Add page is left, so that the "saved" screen can show
 * everything that was added in one go and not only the last one.
 */
data class JustSaved(
    val transaction: TransactionEntity,
    val tagIds: Set<Long> = emptySet(),
    val itemNames: List<String> = emptyList()
)

/** Keeps those entries when the phone is rotated, like the form on the Add page. */
val JustSavedSaver: Saver<SnapshotStateList<JustSaved>, Any> = Saver(
    save = { list ->
        ArrayList(list.map { entry ->
            val t = entry.transaction
            arrayListOf<Any>(
                t.title, t.amountPaise, t.type, t.dateTime, t.paymentMethod, t.description, t.accountId,
                t.imageFile.orEmpty(), ArrayList(entry.tagIds), ArrayList(entry.itemNames)
            )
        })
    },
    restore = { saved ->
        mutableStateListOf<JustSaved>().apply {
            (saved as List<*>).forEach { row ->
                val v = row as List<*>
                add(
                    JustSaved(
                        TransactionEntity(
                            title = v[0] as String,
                            amountPaise = v[1] as Long,
                            type = v[2] as String,
                            dateTime = v[3] as Long,
                            paymentMethod = v[4] as String,
                            description = v[5] as String,
                            accountId = v[6] as Long,
                            imageFile = (v[7] as String).ifEmpty { null }
                        ),
                        (v[8] as List<*>).map { it as Long }.toSet(),
                        (v[9] as List<*>).map { it as String }
                    )
                )
            }
        }
    }
)

private const val TICK_SPEED = 1.7f               // the 4 second animation plays in about 2.4
private const val PLAYED_AT = 0.94f               // by this point of the animation the confetti has gone
private const val MAX_WAIT_MS = 5000L             // the details come anyway if the animation can't play
private const val START_DELAY_MS = 120L           // lets the screen appear before the tick starts
private const val DOCK_MS = 450

private val SidePadding = 20.dp
private val CardPeek = 32.dp                      // room at both sides, where the next card shows
private val CardBaseHeight = 108.dp               // a swipe card without its lines...
private val CardRowHeight = 28.dp                 // ...plus this for each line
private val AnimationSize = 200.dp                // the tick itself is about a third of this
private val TickSlot = 112.dp                     // the room the tick takes above the details (keeps it clear of the text)
private val ButtonsGap = 24.dp
private val ButtonsHeight = 56.dp
private const val BIG_SCALE = 1.6f
private const val SMALL_SCALE = 1.2f

/**
 * Shown after saving: the tick plays in the middle, then moves up and the details appear under it,
 * followed by "Add more" and "Done". It stays until one of them (or Back) is used. The ad sits at
 * the bottom, away from the buttons.
 *
 * @param active false while the screen is closing.
 */
@Composable
fun SavedScreen(
    summary: SavedSummary,
    adHolder: SavedAdHolder,
    active: Boolean,
    onAddMore: () -> Unit,
    onDone: () -> Unit
) {
    // 0 = the tick is big, in the middle; 1 = it is above the details
    val dock = remember { Animatable(0f) }
    var docked by remember { mutableStateOf(false) }
    var played by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The tick moves when its animation has really finished, however long the phone took to start it
        withTimeoutOrNull(MAX_WAIT_MS) { snapshotFlow { played }.first { it } }
        dock.animateTo(1f, tween(DOCK_MS, easing = FastOutSlowInEasing))
        docked = true
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            // On a screen that can't hold the whole ad well, there is none
            val withAd = summary.showAd && SavedAdRules.fits(maxWidth.value, maxHeight.value)

            Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                // The tick, details and buttons stay together, in the middle of the room above the ad
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.Center
                ) {
                    var contentHeight by remember { mutableIntStateOf(0) }
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            // Scrolls on small screens. It also keeps the confetti off the buttons and the ad
                            .verticalScroll(rememberScrollState())
                            .onSizeChanged { contentHeight = it.height },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(TickSlot)
                                .graphicsLayer {
                                    val away = 1f - dock.value
                                    // From the middle of the whole space to its own place above the details
                                    val down = (contentHeight + (ButtonsGap + ButtonsHeight).toPx() -
                                            TickSlot.toPx()) / 2f
                                    translationY = away * down.coerceAtLeast(0f)
                                    scaleX = SMALL_SCALE + (BIG_SCALE - SMALL_SCALE) * away
                                    scaleY = scaleX
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Tick(onPlayed = { played = true })
                        }

                        Details(
                            summary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp)
                                .graphicsLayer {
                                    alpha = dock.value
                                    translationY = (1f - dock.value) * 32.dp.toPx()
                                }
                        )
                    }

                    Spacer(Modifier.height(ButtonsGap))

                    // The buttons' room is always kept. They are only there once they can be seen.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(ButtonsHeight)
                            .padding(horizontal = SidePadding),
                        contentAlignment = Alignment.Center
                    ) {
                        if (docked) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ManuOutlineButton(onClick = onAddMore, modifier = Modifier.weight(1f)) {
                                    Text("Add more")
                                }
                                Spacer(Modifier.width(12.dp))
                                ManuButton(onClick = onDone, modifier = Modifier.weight(1f)) {
                                    Text("Done")
                                }
                            }
                        }
                    }
                }

                if (withAd) {
                    // This gap keeps taps on the buttons from landing on the ad
                    Spacer(Modifier.height(32.dp))
                    SavedAdSpace(adHolder, wanted = active)
                    Spacer(Modifier.height(12.dp))
                } else {
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** The tick animation in the app's own colours, light or dark. */
@Composable
private fun Tick(onPlayed: () -> Unit) {
    val context = LocalContext.current
    val disc = MaterialTheme.colorScheme.primary.toArgb()
    val check = MaterialTheme.colorScheme.onPrimary.toArgb()
    val confetti = IncomeColor.toArgb()
    val soft = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    val json by produceState<String?>(null, disc, check, confetti, soft) {
        value = withContext(Dispatchers.IO) {
            val raw = context.resources.openRawResource(R.raw.txn_saved).bufferedReader().use { it.readText() }
            SavedAnimationColors.apply(raw, disc, check, confetti, soft)
        }
    }
    val text = json ?: return

    val composition by rememberLottieComposition(LottieCompositionSpec.JsonString(text))
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(START_DELAY_MS)
        started = true
    }
    val animationProgress by animateLottieCompositionAsState(composition, isPlaying = started, speed = TICK_SPEED)
    val finished by rememberUpdatedState(onPlayed)
    LaunchedEffect(Unit) {
        snapshotFlow { composition != null && animationProgress >= PLAYED_AT }.first { it }
        finished()
    }
    LottieAnimation(
        composition = composition,
        progress = { animationProgress },
        modifier = Modifier.requiredSize(AnimationSize)
    )
}

@Composable
private fun Details(summary: SavedSummary, modifier: Modifier = Modifier) {
    val single = summary.entries.singleOrNull()
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (single != null) "Transaction saved" else "${summary.entries.size} transactions saved",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // Read out by a screen reader when the screen opens
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        if (single != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SidePadding),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                EntryHeading(single, titleLines = 2)
                EntryCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    EntryRows(rowsOf(single), valueLines = 2)
                }
            }
        } else {
            EntryPager(summary.entries)
        }
    }
}

private fun rowsOf(entry: SavedEntry): List<Pair<String, String>> {
    val transaction = entry.transaction
    return SavedRules.rows(
        income = transaction.type == TYPE_INCOME,
        account = entry.accountName,
        payment = transaction.paymentMethod,
        date = "${formatDateLong(transaction.dateTime)} · ${formatTime(transaction.dateTime)}",
        tags = entry.tagNames,
        items = entry.itemNames
    )
}

/** Several entries: one card each, swiped sideways. The edges of its neighbours show there are more. */
@Composable
private fun EntryPager(entries: List<SavedEntry>) {
    val pager = rememberPagerState { entries.size }
    val allRows = remember(entries) { entries.map(::rowsOf) }
    // Every card is as tall as the fullest one, so nothing moves while swiping
    val cardHeight = (CardBaseHeight + CardRowHeight * allRows.maxOf { it.size }) *
            LocalDensity.current.fontScale.coerceAtLeast(1f)

    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = CardPeek),
        pageSpacing = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .height(cardHeight)
    ) { page ->
        EntryCard(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                EntryHeading(entries[page], titleLines = 1)
                Spacer(Modifier.height(8.dp))
                EntryRows(allRows[page], valueLines = 1)
            }
        }
    }

    Row(
        modifier = Modifier.padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (entries.size <= SavedRules.MAX_DOTS) {
            repeat(entries.size) { i ->
                Box(
                    Modifier
                        .padding(end = 6.dp)
                        .size(6.dp)
                        .background(
                            if (i == pager.currentPage) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape
                        )
                )
            }
            Spacer(Modifier.width(4.dp))
        }
        Text(
            SavedRules.pageLabel(pager.currentPage, entries.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EntryCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
    }
}

/** The amount (large) and the title. */
@Composable
private fun EntryHeading(entry: SavedEntry, titleLines: Int) {
    val transaction = entry.transaction
    val income = transaction.type == TYPE_INCOME
    Text(
        formatSignedMoney(if (income) transaction.amountPaise else -transaction.amountPaise, entry.currency),
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.Bold,
        color = if (income) IncomeColor else ExpenseColor,
        maxLines = 1
    )
    Text(
        transaction.title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = titleLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun EntryRows(rows: List<Pair<String, String>>, valueLines: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { (label, value) ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.End,
                    maxLines = valueLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}