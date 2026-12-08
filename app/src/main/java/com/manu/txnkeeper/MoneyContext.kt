package com.manu.txnkeeper

import androidx.compose.runtime.compositionLocalOf

/**
 * The currency of the money a group of screens is showing, handed down to every piece of the screen
 * without passing it through each function. The Stats page sets it once (all its charts and cards
 * show one currency at a time, see AccountCurrencies); anything below reads it with
 * `LocalMoneyCurrency.current` and passes it to formatMoney.
 */
val LocalMoneyCurrency = compositionLocalOf { DEFAULT_CURRENCY }
