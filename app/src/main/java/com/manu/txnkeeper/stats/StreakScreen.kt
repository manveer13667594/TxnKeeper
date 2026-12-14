package com.manu.txnkeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manu.manudesignsystem.components.ManuCard
import com.manu.manudesignsystem.components.ManuScaffold
import com.manu.manudesignsystem.components.ManuTopBar
import com.manu.txnkeeper.data.local.TransactionDao
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Amber, not green and red: those two already mean income and expense in the app
private val AMBER = Color(0xFFE69F00)
/** Numbers on a filled amber dot: dark, which reads better on amber than white does. */
private val ON_AMBER = Color(0xFF1F1500)
private val DOT = 26.dp
private val GAP = 5.dp
private val MONTH_ROW = 18.dp

/** At least this many months are drawn, so a new user's chart does not look almost empty. */
private const val MIN_MONTHS = 2
/** No more than this many months (ten years), whatever old dates there are. */
private const val MAX_MONTHS = 120
private val MONTH_SPACE = 20.dp
private val MONTH_MIN_WIDTH = 64.dp

/**
 * The Streak page: a calendar chart with one block per month, one column per week (Monday on top) and
 * one dot per day; the newest month is on the right, swipe to see older ones. Filled amber = the app was
 * opened that day, amber ring = it was not, grey = before the app was installed. A number in any dot is how
 * many transactions are dated that day ("9+" for more than nine). Tapping a dot says it in words.
 *
 * [usedDays] are the day numbers (see ProfileStats.dayNumber) on which the app was really opened.
 * [firstDay] is the day the app was installed ("Active since").
 */
@Composable
fun StreakScreen(
    dao: TransactionDao,
    usedDays: Set<Long>,
    firstDay: Long,
    streak: ProfileStats.Streak,
    onClose: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val today = ActivityLog.todayNumber()
    val offset = remember { TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000 }
    val countsFlow = remember(dao) { dao.observeDayCounts(offset) }
    val dayCounts by countsFlow.collectAsState(initial = emptyList())
    val counts = remember(dayCounts) { dayCounts.associate { it.day to it.txnCount } }
    var selected by rememberSaveable { mutableLongStateOf(today) }

    // The app is open right now, so today counts even if it has not been written down yet
    fun opened(day: Long) = day == today || day in usedDays

    // Day number 0 (1 Jan 1970) was a Thursday: this is 0 for Monday up to 6 for Sunday
    fun weekday(day: Long) = Math.floorMod(day + 3, 7L).toInt()
    // Year * 12 + month, to count how many months apart two days are
    fun monthIndex(day: Long): Int = Calendar.getInstance(TimeZone.getTimeZone("UTC")).run {
        timeInMillis = day * 86_400_000L
        get(Calendar.YEAR) * 12 + get(Calendar.MONTH)
    }
    // Old transactions are shown too (grey), so the chart starts at whichever is older
    val oldest = minOf(firstDay, dayCounts.minOfOrNull { it.day } ?: today, today)
    val months = (monthIndex(today) - monthIndex(oldest) + 1).coerceIn(MIN_MONTHS, MAX_MONTHS)

    // Day numbers are already in the phone's time zone, so they are formatted as UTC
    fun formatter(pattern: String) =
        SimpleDateFormat(pattern, Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val fullDate = remember { formatter("EEE, d MMM yyyy") }
    val monthTitle = remember { formatter("MMM yyyy") }
    fun date(day: Long) = Date(day * 86_400_000L)

    // The chart's own letters are sized in dp, so a big system font does not push them out of the dots
    val density = LocalDensity.current
    val tiny = with(density) { 11.dp.toSp() }
    val label = MaterialTheme.typography.labelSmall.copy(fontSize = tiny, lineHeight = tiny)

    ManuScaffold(
        contentPadding = PaddingValues(horizontal = 20.dp),
        topBar = {
            ManuTopBar(
                title = "Streak",
                modifier = Modifier.padding(horizontal = 20.dp),
                navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
                onNavigationClick = onClose
            )
        }
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Count("Current", streak.current, Modifier.weight(1f))
                Count("Best", streak.best, Modifier.weight(1f))
            }

            ManuCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    // Weekday names beside their rows
                    Column(
                        modifier = Modifier.padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(GAP)
                    ) {
                        Spacer(Modifier.height(MONTH_ROW))
                        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { name ->
                            Box(Modifier.height(DOT), contentAlignment = Alignment.CenterStart) {
                                Text(name, style = label, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                    // Newest month first from the right
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        reverseLayout = true,
                        horizontalArrangement = Arrangement.spacedBy(MONTH_SPACE)
                    ) {
                        items(count = months) { back ->
                            val month = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = today * 86_400_000L
                                set(Calendar.DAY_OF_MONTH, 1)
                                add(Calendar.MONTH, -back)
                            }
                            val first = Math.floorDiv(month.timeInMillis, 86_400_000L)
                            val length = month.getActualMaximum(Calendar.DAY_OF_MONTH)
                            val last = minOf(first + length - 1, today)   // days to come are not drawn
                            val lead = weekday(first)                     // empty places before the 1st
                            val columns = (lead + (last - first).toInt() + 1 + 6) / 7

                            Column(
                                modifier = Modifier.widthIn(min = MONTH_MIN_WIDTH),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(Modifier.height(MONTH_ROW)) {
                                    Text(
                                        monthTitle.format(date(first)),
                                        style = label,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Spacer(Modifier.height(GAP))
                                Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                                    repeat(columns) { column ->
                                        Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                                            repeat(7) { row ->
                                                val day = first + column * 7 + row - lead
                                                if (day < first || day > last) {
                                                    Spacer(Modifier.size(DOT))
                                                } else {
                                                    val installed = day >= firstDay
                                                    val used = installed && opened(day)
                                                    Dot(
                                                        color = when {
                                                            !installed -> scheme.surfaceVariant
                                                            used -> AMBER
                                                            else -> Color.Transparent
                                                        },
                                                        size = DOT,
                                                        number = countLabel(counts[day] ?: 0),
                                                        numberColor = when {
                                                            !installed -> scheme.onSurfaceVariant
                                                            used -> ON_AMBER
                                                            else -> scheme.onSurface
                                                        },
                                                        outline = if (installed && !used) AMBER else null,
                                                        ring = if (day == selected) scheme.onSurface else null,
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .clickable { selected = day }
                                                            .semantics { contentDescription = fullDate.format(date(day)) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---- The tapped day in words
            val count = counts[selected] ?: 0
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(fullDate.format(date(selected)), style = MaterialTheme.typography.titleMedium)
                val dated = if (count == 1) "1 transaction" else "$count transactions"
                Text(
                    when {
                        selected < firstDay -> "Before the app was installed · $dated"
                        opened(selected) -> "App opened · $dated"
                        else -> "App not opened · $dated"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            }

            // ---- What the dots mean
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Legend(AMBER, "App opened (counts for the streak)")
                Legend(Color.Transparent, "App not opened", outline = AMBER)
                Legend(scheme.surfaceVariant, "Before the app was installed")
                Legend(AMBER, "A number is the transactions dated that day", number = "3")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** What is written in a dot: nothing for no transactions, "9+" above nine. */
private fun countLabel(count: Int): String? = when {
    count <= 0 -> null
    count > 9 -> "9+"
    else -> count.toString()
}

/** One day. [outline] is the ring of a day the app was not opened; [ring] marks the tapped day, outside it. */
@Composable
private fun Dot(
    color: Color,
    size: Dp,
    number: String?,
    ring: Color?,
    modifier: Modifier = Modifier,
    numberColor: Color = ON_AMBER,
    outline: Color? = null
) {
    val small = with(LocalDensity.current) { (size * 0.42f).toSp() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .then(if (ring != null) Modifier.border(2.dp, ring, CircleShape).padding(3.dp) else Modifier)
            .background(color, CircleShape)
            .then(if (outline != null) Modifier.border(2.dp, outline, CircleShape) else Modifier)
    ) {
        if (number != null) {
            Text(
                number,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = small, lineHeight = small),
                fontWeight = FontWeight.Bold,
                color = numberColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun Count(label: String, days: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(ProfileStats.days(days), style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Legend(color: Color, text: String, number: String? = null, outline: Color? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Dot(color, 18.dp, number, ring = null, outline = outline)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
