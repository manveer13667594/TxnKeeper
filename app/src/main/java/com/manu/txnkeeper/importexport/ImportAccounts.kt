package com.manu.txnkeeper

/*
 * Two small rules for files (CSV / PDF), with no Android code so they can be unit-tested.
 */

object ImportAccounts {

    /**
     * The account name a row of a file goes to. Money is never relabelled: when the file says the
     * row is in [rowCurrency] but the account of that name already uses another currency, the row
     * goes to a separate account called "Name (USD)" instead of silently turning rupees into dollars.
     *
     * [currencyOf] gives the currency of an existing account by its lower-case name, or null when
     * there is no such account. A row without a currency (an older file) just uses the name.
     */
    fun targetName(name: String, rowCurrency: String?, currencyOf: (String) -> String?): String {
        val base = name.trim()
        if (rowCurrency == null) return base
        val known = currencyOf(base.lowercase()) ?: return base
        return if (known == rowCurrency) base else "$base ($rowCurrency)"
    }
}

/**
 * The "Income / Expense / Net" lines at the top of an export. One currency gives one line, as before.
 * Several currencies give one line each, starting with the code, because they are never added together.
 */
fun exportSummaryLines(rows: List<TxnRow>): List<String> {
    if (rows.isEmpty()) {
        return listOf("Income ${formatMoney(0L)}     Expense ${formatMoney(0L)}     Net ${formatBalance(0L)}")
    }
    val groups = rows.groupBy { Currencies.clean(it.currency) }
    val many = groups.size > 1
    return groups.map { (code, list) ->
        val income = list.filter { it.type == "INCOME" }.sumOf { it.amountPaise }
        val expense = list.filter { it.type == "EXPENSE" }.sumOf { it.amountPaise }
        (if (many) "$code   " else "") +
            "Income ${formatMoney(income, code)}     Expense ${formatMoney(expense, code)}     Net ${formatBalance(income - expense, code)}"
    }
}
