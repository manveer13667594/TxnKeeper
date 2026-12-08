package com.manu.txnkeeper

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs

/*
 * Currencies.
 *
 * Every account has ONE currency (a 3-letter code such as "INR" or "USD"), and every transaction
 * is in the currency of its account. Amounts are never converted between currencies.
 *
 * How amounts are stored does not change: always as whole "hundredths" in a Long (1250 = 12.50),
 * whatever the currency (see Money.kt). For a currency without cents (yen), the hundredths are
 * simply never shown: 125000 is displayed as ¥1,250. That is why currencies with THREE decimals
 * (Kuwaiti dinar and similar) are not offered: they would lose their third digit.
 *
 * Pure Kotlin (no Android code), so it can be unit-tested.
 */

/** The currency every existing account has, and the one used when nothing else is known. */
const val DEFAULT_CURRENCY = "INR"

/** One currency the user can choose: its code, the symbol shown before amounts, its name, and the decimals shown. */
data class CurrencyOption(
    val code: String,
    val symbol: String,
    val name: String,
    /** 0 (yen, won...) or 2 (rupee, dollar, euro...): how many decimals are ever shown. */
    val digits: Int
)

object Currencies {

    /** Shown first in the picker, in this order. */
    val PINNED_CODES: List<String> = listOf("INR", "USD", "CAD", "EUR", "JPY", "CNY", "GBP", "AUD", "AED")

    // Symbols written by hand: the phone's own symbol for a currency changes with the language
    // ("$" can mean five currencies), and this keeps the app's text the same everywhere.
    private val SYMBOLS: Map<String, String> = mapOf(
        "INR" to "₹",
        "USD" to "$",
        "CAD" to "CA$",
        "AUD" to "A$",
        "NZD" to "NZ$",
        "SGD" to "S$",
        "HKD" to "HK$",
        "EUR" to "€",
        "GBP" to "£",
        "JPY" to "¥",
        "CNY" to "CN¥",
        "KRW" to "₩",
        "RUB" to "₽",
        "TRY" to "₺",
        "ILS" to "₪",
        "PHP" to "₱",
        "VND" to "₫",
        "THB" to "฿",
        "NGN" to "₦",
        "UAH" to "₴",
        "PKR" to "Rs",
        "NPR" to "Rs",
        "LKR" to "Rs",
        "BDT" to "৳",
        "AED" to "AED",
        "SAR" to "SAR",
        "QAR" to "QAR",
        "CHF" to "CHF"
    )

    /** Every currency the app offers (0 or 2 decimals), pinned ones first, the rest A to Z by name. */
    val all: List<CurrencyOption> by lazy {
        val found = try {
            Currency.getAvailableCurrencies().orEmpty()
        } catch (_: Throwable) {
            emptySet()
        }
        // Only money in use today: the currency of some country's locale (the system list also holds
        // retired ones such as the old Afghan afghani or the pre-2006 Ghana cedi)
        val inUse = try {
            Locale.getAvailableLocales()
                .filter { it.country.isNotEmpty() }
                .mapNotNull { try { Currency.getInstance(it) } catch (_: Throwable) { null } }
                .map { it.currencyCode }
                .toSet()
        } catch (_: Throwable) {
            emptySet()
        }
        val current = if (inUse.size > 50) found.filter { it.currencyCode in inUse } else found.toList()
        val built = current
            .filter { it.defaultFractionDigits == 0 || it.defaultFractionDigits == 2 }
            .filter { it.currencyCode.length == 3 && it.currencyCode.all { c -> c in 'A'..'Z' } }
            .map { build(it) }
            // Pseudo "currencies" (gold, test codes) and the ones with no name worth showing
            .filterNot { it.code.startsWith("X") }
            .associateBy { it.code }
            .toMutableMap()
        // If the phone knows none of the pinned ones (it always does), they are still available
        PINNED_CODES.forEach { code -> if (code !in built) built[code] = fallback(code) }
        val pinned = PINNED_CODES.mapNotNull { built[it] }
        val rest = built.values.filter { it.code !in PINNED_CODES }.sortedBy { it.name.lowercase(Locale.ROOT) }
        pinned + rest
    }

    /** Just the pinned ones, in order. */
    val pinned: List<CurrencyOption> by lazy { all.filter { it.code in PINNED_CODES }.sortedBy { PINNED_CODES.indexOf(it.code) } }

    /** Everything that is not pinned, A to Z. */
    val others: List<CurrencyOption> by lazy { all.filter { it.code !in PINNED_CODES } }

    /** True for a code the app can show. */
    fun isSupported(code: String?): Boolean = code != null && all.any { it.code == code }

    /** The currency of the phone's region (for a new account), or [DEFAULT_CURRENCY] when it is unknown or not offered. */
    fun forPhone(): String {
        val code = try {
            Currency.getInstance(Locale.getDefault())?.currencyCode
        } catch (_: Throwable) {
            null
        }
        return clean(code)
    }

    /**
     * The app-wide default currency picked in Settings > Defaults, or null for "automatic" (the phone's
     * region). AppSettings keeps it up to date; everything else reads it through [appDefault].
     */
    @Volatile
    var preferred: String? = null

    /**
     * The app-wide default: what a new account starts with, and the first guess when a text only says
     * "$" or "¥". An account's own currency still decides how its amounts are shown; this never changes one.
     */
    fun appDefault(): String = preferred?.takeIf { isSupported(it) } ?: forPhone()

    /** A code that can be trusted: unknown or blank text becomes [DEFAULT_CURRENCY]. */
    fun clean(code: String?): String {
        val c = code?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return if (isSupported(c)) c else DEFAULT_CURRENCY
    }

    /** The option for a code (a made-up one for a code the app does not know, so nothing crashes). */
    fun optionFor(code: String?): CurrencyOption {
        val c = code?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return all.firstOrNull { it.code == c } ?: fallback(if (c.length == 3) c else DEFAULT_CURRENCY)
    }

    /**
     * Finds a currency in text from a receipt, a file or the user: a symbol ("₹", "$"), a code ("usd")
     * or a name. Returns null when it is not clear. "$" alone is ambiguous, so it gives null here:
     * the caller then uses the account's own currency.
     */
    fun fromText(text: String?): String? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        val upper = t.uppercase(Locale.ROOT)
        all.firstOrNull { it.code == upper }?.let { return it.code }
        return when (t) {
            "₹" -> "INR"
            "€" -> "EUR"
            "£" -> "GBP"
            "₩" -> "KRW"
            "¥", "￥" -> null     // yen or yuan: unclear
            "$" -> null           // dollar of many countries
            "CA$", "C$" -> "CAD"
            "US$" -> "USD"
            "A$", "AU$" -> "AUD"
            "NZ$" -> "NZD"
            "HK$" -> "HKD"
            "S$", "SG$" -> "SGD"
            "₽" -> "RUB"
            "₺" -> "TRY"
            "₪" -> "ILS"
            "₱" -> "PHP"
            "₫" -> "VND"
            "฿" -> "THB"
            "₦" -> "NGN"
            "₴" -> "UAH"
            "৳" -> "BDT"
            "CN¥", "RMB" -> "CNY"
            "JP¥" -> "JPY"
            else -> null
        }
    }

    private fun build(c: Currency): CurrencyOption {
        val code = c.currencyCode
        val name = try {
            c.getDisplayName(Locale.ENGLISH)
        } catch (_: Throwable) {
            code
        }
        return CurrencyOption(
            code = code,
            symbol = SYMBOLS[code] ?: symbolFromPhone(c),
            name = name,
            digits = if (c.defaultFractionDigits == 0) 0 else 2
        )
    }

    private fun fallback(code: String): CurrencyOption = CurrencyOption(
        code = code,
        symbol = SYMBOLS[code] ?: code,
        name = when (code) {
            "INR" -> "Indian Rupee"
            "USD" -> "US Dollar"
            "CAD" -> "Canadian Dollar"
            "EUR" -> "Euro"
            "JPY" -> "Japanese Yen"
            "CNY" -> "Chinese Yuan"
            "GBP" -> "British Pound"
            "AUD" -> "Australian Dollar"
            "AED" -> "UAE Dirham"
            else -> code
        },
        digits = if (code == "JPY" || code == "KRW" || code == "VND") 0 else 2
    )

    private fun symbolFromPhone(c: Currency): String =
        try {
            c.getSymbol(Locale.US).ifBlank { c.currencyCode }
        } catch (_: Throwable) {
            c.currencyCode
        }
}

/** The text put before an amount: "₹", "$", "CA$", or "AED " (a code gets a space after it). */
fun currencySymbol(currency: String = DEFAULT_CURRENCY): String {
    val symbol = Currencies.optionFor(currency).symbol
    return if (symbol.last().isLetter()) "$symbol " else symbol
}

/** The same without the trailing space, for labels such as "Amount (₹)". */
fun currencyLabel(currency: String = DEFAULT_CURRENCY): String = Currencies.optionFor(currency).symbol

/** How many decimals this currency shows: 0 or 2. */
fun currencyDigits(currency: String = DEFAULT_CURRENCY): Int = Currencies.optionFor(currency).digits

// ------------------------------------------------------------------ showing money

// NumberFormat is slow to create and not thread-safe: each thread keeps its own, one set per currency.
private class MoneyFormats(val whole: NumberFormat, val withDecimals: NumberFormat)

private val formatsPerThread = ThreadLocal.withInitial { HashMap<String, MoneyFormats>() }

private fun formatsFor(currency: String): MoneyFormats {
    val map = formatsPerThread.get()!!
    return map.getOrPut(currency) {
        // Indian grouping (12,34,567) for the rupee, the usual 1,234,567 for everything else
        val locale = if (currency == "INR") Locale("en", "IN") else Locale.US
        fun make(decimals: Int) = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
            roundingMode = RoundingMode.HALF_UP
        }
        MoneyFormats(whole = make(0), withDecimals = make(2))
    }
}

/**
 * Money for display, from whole hundredths: 125050 -> "₹1,250.50", "$1,250.50", "¥1,251" (yen).
 * Decimals appear only when there is something to show, as before.
 */
fun formatMoney(paise: Long, currency: String = DEFAULT_CURRENCY): String {
    val code = Currencies.clean(currency)
    val formats = formatsFor(code)
    val value = BigDecimal.valueOf(paise, 2)
    val noDecimals = currencyDigits(code) == 0
    val nf = if (noDecimals || paise % 100L == 0L) formats.whole else formats.withDecimals
    return currencySymbol(code) + nf.format(value)
}

/** ₹1,250 or −₹300: for balances, which have no "+" sign. */
fun formatBalance(paise: Long, currency: String = DEFAULT_CURRENCY): String =
    if (paise < 0) "−" + formatMoney(abs(paise), currency) else formatMoney(paise, currency)

/** +₹300 / −₹300 (zero has no sign). */
fun formatSignedMoney(paise: Long, currency: String = DEFAULT_CURRENCY): String =
    when {
        paise == 0L -> formatMoney(0L, currency)
        paise < 0 -> "−" + formatMoney(abs(paise), currency)
        else -> "+" + formatMoney(paise, currency)
    }

/**
 * Short money for chart labels. The rupee keeps Indian units (950, 1.2K, 1.5L, 2.3Cr); every other
 * currency uses K, M and B (950, 1.2K, 1.5M, 2.3B).
 */
fun compactMoney(paise: Long, currency: String = DEFAULT_CURRENCY): String {
    val code = Currencies.clean(currency)
    val units = abs(paise) / 100.0
    val text = if (code == "INR") {
        when {
            units >= 1e7 -> trimOneDecimal(units / 1e7) + "Cr"
            units >= 1e5 -> trimOneDecimal(units / 1e5) + "L"
            units >= 1e3 -> trimOneDecimal(units / 1e3) + "K"
            else -> trimOneDecimal(units)
        }
    } else {
        when {
            units >= 1e9 -> trimOneDecimal(units / 1e9) + "B"
            units >= 1e6 -> trimOneDecimal(units / 1e6) + "M"
            units >= 1e3 -> trimOneDecimal(units / 1e3) + "K"
            else -> trimOneDecimal(units)
        }
    }
    return (if (paise < 0) "−" else "") + currencySymbol(code) + text
}

private fun trimOneDecimal(v: Double): String {
    val s = String.format(Locale.US, "%.1f", v)
    return if (s.endsWith(".0")) s.dropLast(2) else s
}

/** What to say when an amount is above [MAX_PAISE], in the account's currency. */
fun amountTooLargeMessage(currency: String = DEFAULT_CURRENCY): String =
    "Amount too large. The maximum is ${formatMoney(MAX_PAISE, currency)}."

/**
 * Several balances kept apart by currency, as one line: "₹1,250 · $40". Used where accounts of
 * different currencies would otherwise be added together, which makes no sense.
 */
fun formatBalancesByCurrency(totals: Map<String, Long>): String =
    totals.entries
        .sortedWith(compareBy({ Currencies.PINNED_CODES.indexOf(it.key).let { i -> if (i < 0) 999 else i } }, { it.key }))
        .joinToString("  ·  ") { formatBalance(it.value, it.key) }

/**
 * The currencies that match what the user typed in the picker's search box: by code ("usd"), name
 * ("dollar") or symbol ("€"). An empty search gives everything, pinned ones first.
 */
fun searchCurrencies(query: String): List<CurrencyOption> {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return Currencies.all
    return Currencies.all.filter {
        it.code.lowercase(Locale.ROOT).contains(q) ||
            it.name.lowercase(Locale.ROOT).contains(q) ||
            it.symbol.lowercase(Locale.ROOT).contains(q)
    }
}

/**
 * An amount as written in a file or on a receipt ("$1,250.50", "USD 12", "12.50 EUR", "Rs. 300", "₹45"):
 * the number part, and the currency it names when that is clear. "$" and "¥" alone name no single
 * currency, so they are removed and give null (the account's own currency is then used).
 */
fun splitAmountText(text: String): Pair<String, String?> {
    var s = text.trim().replace('\u00A0', ' ')
    var found: String? = null

    // A 3-letter code in front or behind: "USD 12", "12 EUR"
    val front = Regex("""^([-+(]?)\s*([A-Za-z]{3})\s*(?=[\d.,])""").find(s)
    if (front != null) {
        val code = front.groupValues[2].uppercase(Locale.ROOT)
        if (Currencies.isSupported(code)) {
            found = code
            s = front.groupValues[1] + s.substring(front.range.last + 1)
        }
    }
    val back = Regex("""(?<=[\d.,])\s*([A-Za-z]{3})\s*\)?$""").find(s)
    if (back != null) {
        val code = back.groupValues[1].uppercase(Locale.ROOT)
        if (Currencies.isSupported(code)) {
            found = found ?: code
            s = s.substring(0, back.range.first) + (if (back.value.trimEnd().endsWith(")")) ")" else "")
        }
    }

    // "Rs", "Rs." and "INR" words in front
    val rs = Regex("""^([-+(]?)\s*rs\.?\s*(?=[\d.,])""", RegexOption.IGNORE_CASE).find(s)
    if (rs != null) {
        found = found ?: "INR"
        s = rs.groupValues[1] + s.substring(rs.range.last + 1)
    }

    // Symbols, longest first so "CA$" is removed before "$"
    for (symbol in AMOUNT_SYMBOLS) {
        if (symbol in s) {
            val code = Currencies.fromText(symbol)
            if (code != null) found = found ?: code
            s = s.replace(symbol, "")
        }
    }
    return s.replace(" ", "").trim() to found
}

private val AMOUNT_SYMBOLS: List<String> = listOf(
    "CA$", "AU$", "NZ$", "HK$", "US$", "CN¥", "JP¥", "A$", "C$", "S$",
    "₹", "€", "£", "¥", "￥", "$", "₩", "₽", "₺", "₪", "₱", "₫", "฿", "₦", "₴", "৳"
)
