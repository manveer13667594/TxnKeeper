package com.manu.txnkeeper

import com.manu.txnkeeper.data.local.AccountSummary

/*
 * Which currency each account uses, and the one rule that keeps money honest:
 * amounts of different currencies are NEVER added together.
 *
 * Wherever the app shows a total (balance, income, expense, a chart), it shows it for ONE currency.
 * When the accounts in view all share a currency nothing changes for the user. When they do not
 * ("All accounts" with a rupee and a dollar account) the home card lists each currency on its own row,
 * and the screens with charts show one currency at a time and let the user switch.
 *
 * Pure Kotlin (no Android code), so it is unit-tested: see AccountCurrenciesTest.
 */
class AccountCurrencies(private val accounts: List<AccountSummary>) {

    private val byId: Map<Long, String> = accounts.associate { it.id to Currencies.clean(it.currency) }

    /** The currencies in use, in the order the accounts were made (the first account's currency first). */
    val currencies: List<String> = accounts.map { Currencies.clean(it.currency) }.distinct()

    /** True when the accounts do not all use the same currency. */
    val isMixed: Boolean get() = currencies.size > 1

    /** The currency of one account (the default for an id nobody knows, such as a deleted account). */
    fun of(accountId: Long): String = byId[accountId] ?: DEFAULT_CURRENCY

    /** The same as a lookup for rows, handy as `currencyOf(txn.accountId)`. */
    val lookup: (Long) -> String get() = this::of

    /**
     * The currency a screen shows its totals in.
     * - One account chosen: that account's currency.
     * - All accounts, one currency in use: that currency.
     * - All accounts, several currencies: [picked] if it is still in use, else the first one.
     */
    fun scope(accountId: Long?, picked: String? = null): String =
        accountId?.let { of(it) }
            ?: picked?.takeIf { it in currencies }
            ?: currencies.firstOrNull()
            ?: DEFAULT_CURRENCY

    /** The next currency after [current], wrapping around (the "switch currency" tap). */
    fun next(current: String): String {
        if (currencies.size < 2) return current
        val i = currencies.indexOf(current)
        return currencies[(i + 1) % currencies.size]
    }

    /** The balances of the accounts that use [currency] (or of one account, when [accountId] is given). */
    fun balance(currency: String, accountId: Long? = null): Long =
        accounts.filter { (accountId == null || it.id == accountId) && of(it.id) == currency }.sumOf { it.balancePaise }

    /** Every currency with the total balance of its accounts, in [currencies] order. */
    fun balancesByCurrency(): Map<String, Long> =
        currencies.associateWith { code -> accounts.filter { of(it.id) == code }.sumOf { it.balancePaise } }

    /** The opening balances of the accounts that use [currency]. */
    fun openingBalance(currency: String, accountId: Long? = null): Long =
        accounts.filter { (accountId == null || it.id == accountId) && of(it.id) == currency }.sumOf { it.openingBalancePaise }
}
