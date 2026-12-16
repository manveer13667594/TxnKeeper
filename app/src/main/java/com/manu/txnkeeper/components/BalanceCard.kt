package com.manu.txnkeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.manu.txnkeeper.ui.theme.ExpenseColor
import com.manu.txnkeeper.ui.theme.IncomeColor
import kotlin.math.abs

/** A small "▲ 12%" next to Income or Expense (the Stats page fills it in; the home card leaves it out). */
class CardChange(val text: String, val color: Color)

/**
 * The balance card, the same on Home and on Stats. Top to bottom, in as little height as it can:
 *  1. label and big balance, with a tiny trend chart on the right
 *  2. Income and Expense on one line
 *  3. one tile per currency (only when several are in use); tapping one switches the card to it
 *  4. the accounts that add up to the balance, written as an addition
 */
@Composable
internal fun BalanceCard(
    label: String,
    balance: Long,
    currency: String,
    income: Long,
    expense: Long,
    trend: List<Long>,
    trendLabel: String?,
    modifier: Modifier = Modifier,
    /** True for a net change (shown with a + or −) instead of a balance. */
    signedBalance: Boolean = false,
    incomeChange: CardChange? = null,
    expenseChange: CardChange? = null,
    /** Every currency's balance when several are in use (empty otherwise). */
    currencyBalances: Map<String, Long> = emptyMap(),
    /** Name and balance of each account inside [balance] (empty when the card is one account). */
    accountParts: List<Pair<String, Long>> = emptyList(),
    /** Below 1 while the balance shown is not the accounts' total (the Stats chart is being touched). */
    accountsAlpha: Float = 1f,
    onPickCurrency: (String) -> Unit = {},
    /** The home card is tapped to open the charts, so it says so. */
    showChartsHint: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            // A clean surface lifted off the page by a soft shadow, like the transaction cards below it
            .shadow(4.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .clip(shape)
            .background(scheme.surface)
            .border(1.dp, scheme.onSurface.copy(alpha = 0.06f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Column {
            // 1. Label + balance, trend on the right
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (showChartsHint) {
                            Text(
                                text = "  Charts",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.primary,
                                maxLines = 1
                            )
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = if (signedBalance) formatSignedMoney(balance, currency) else formatBalance(balance, currency),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (balance < 0) ExpenseColor else scheme.onSurface,
                        maxLines = 1
                    )
                }
                if (trend.size >= 2) {
                    Column(
                        modifier = Modifier.padding(start = 12.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Sparkline(
                            values = trend,
                            modifier = Modifier.size(width = 96.dp, height = 32.dp)
                        )
                        if (trendLabel != null) {
                            // What the line covers, and how much the balance moved over that time
                            val moved = trend.last() - trend.first()
                            Row {
                                Text(
                                    text = "$trendLabel ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                                Text(
                                    text = formatSignedMoney(moved, currency),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (moved >= 0) IncomeColor else ExpenseColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 2. Income and Expense, side by side on one line
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowPill("Income", formatMoney(income, currency), IncomeColor, Icons.Default.ArrowDownward, incomeChange, Modifier.weight(1f))
                FlowPill("Expense", formatMoney(expense, currency), ExpenseColor, Icons.Default.ArrowUpward, expenseChange, Modifier.weight(1f))
            }

            // 3. Currencies
            if (currencyBalances.size > 1) {
                CurrencyLine(currencyBalances, selected = Currencies.clean(currency), onPick = onPickCurrency)
            }

            // 4. Accounts, right under the currencies so what a tap changes is seen there
            if (accountParts.isNotEmpty()) {
                AccountEquation(accountParts, currency, Modifier.alpha(accountsAlpha))
            }
        }
    }
}

/** Income or Expense: a coloured arrow, the word, the amount and (on Stats) the change on one line. */
@Composable
private fun FlowPill(
    label: String,
    value: String,
    color: Color,
    icon: ImageVector,
    change: CardChange?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.11f))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 3.dp),
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 5.dp).weight(1f, fill = false)
        )
        if (change != null) {
            Text(
                text = change.text,
                style = MaterialTheme.typography.labelSmall,
                color = change.color,
                maxLines = 1,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    }
}

/**
 * The accounts that make up the balance, written as one addition on a single line:
 * Main ₹40,000 + Cash ₹11,253 = ₹51,253. It scrolls sideways when it is longer than the card.
 */
@Composable
private fun AccountEquation(parts: List<Pair<String, Long>>, currency: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val state = rememberLazyListState()
    val total = parts.sumOf { it.second }
    LazyRow(
        state = state,
        modifier = modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        // When it fits there is nothing to scroll, so a swipe here still opens the camera or voice
        userScrollEnabled = state.canScrollForward || state.canScrollBackward
    ) {
        itemsIndexed(parts) { index, part ->
            val (name, paise) = part
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (index > 0 || paise < 0) {
                    Text(
                        text = if (paise < 0) "−" else "+",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (paise < 0) ExpenseColor else scheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = formatMoney(abs(paise), currency),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (paise < 0) ExpenseColor else scheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }
        if (parts.size > 1) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "=",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text(
                        text = formatBalance(total, currency),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (total < 0) ExpenseColor else scheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Each currency with its full balance on one tile. Up to three share the whole width; more scroll sideways.
 * The one the card shows is filled, the others are only outlined and dimmed.
 */
@Composable
internal fun CurrencyLine(balances: Map<String, Long>, selected: String, onPick: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val entries = balances.entries.toList()
    // Opens with the chosen currency in view
    val state = rememberLazyListState(entries.indexOfFirst { it.key == selected }.coerceAtLeast(0))
    val gap = 8.dp
    val shape = RoundedCornerShape(12.dp)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        // Up to three fill the row evenly; with more, part of the next one shows, so it is clear it scrolls
        val across = if (entries.size > 3) 3.3f else entries.size.toFloat()
        val share = (maxWidth - gap * (if (entries.size > 3) 3 else entries.size - 1)) / across
        LazyRow(
            state = state,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap),
            userScrollEnabled = state.canScrollForward || state.canScrollBackward
        ) {
            items(entries.size, key = { entries[it].key }) { index ->
                val (code, balance) = entries[index]
                val chosen = code == selected
                val content = if (chosen) scheme.surface else scheme.onSurfaceVariant
                Row(
                    modifier = Modifier
                        .widthIn(min = share)
                        .clip(shape)
                        .background(if (chosen) scheme.onSurface else Color.Transparent)
                        .border(1.dp, if (chosen) scheme.onSurface else scheme.onSurface.copy(alpha = 0.14f), shape)
                        .clickable { onPick(code) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = code,
                        style = MaterialTheme.typography.labelSmall,
                        color = content,
                        maxLines = 1
                    )
                    Text(
                        text = formatBalance(balance, code),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                        color = if (balance < 0 && !chosen) ExpenseColor else content,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        }
    }
}
