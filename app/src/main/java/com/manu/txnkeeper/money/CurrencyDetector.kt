package com.manu.txnkeeper

import com.manu.txnkeeper.data.local.AccountSummary
import java.util.Locale

/*
 * Reading the currency out of text (a scanned receipt, a bank message, something you said) and
 * turning it into the account the amount belongs to.
 *
 * Every account has one currency and every transaction is in its account's currency (Currencies.kt),
 * so "the receipt says USD" means "use the account that holds USD". Nothing is ever converted.
 *
 * Pure Kotlin (no Android code), so it is unit-tested: see CurrencyDetectorTest.
 */

/**
 * A currency found in text. [candidates] are the 3-letter codes it could be, most usual first:
 * "USD" has one ("exact"), but a bare "$" could be USD, CAD, AUD... and "¥" is yen or yuan.
 * [CurrencyChoice] settles the doubtful ones with the user's accounts and their default currency.
 */
data class CurrencyMention(val candidates: List<String>) {
    init {
        require(candidates.isNotEmpty())
    }

    /** The usual reading: the first candidate. */
    val primary: String get() = candidates.first()

    /** True when the text names one currency without doubt. */
    val isExact: Boolean get() = candidates.size == 1
}

object CurrencyDetector {

    private val DOLLARS = listOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD", "MXN")
    private val YEN = listOf("JPY", "CNY")
    private val RUPEES = listOf("INR", "PKR", "NPR", "LKR")

    /** Common 3-letter codes: accepted in any letter case next to a number ("usd 5", "Eur 12"). */
    private val COMMON_CODES = listOf(
        "inr", "usd", "eur", "gbp", "cad", "aud", "aed", "chf", "jpy", "cny", "sgd", "hkd", "nzd",
        "sar", "qar", "myr", "thb", "krw", "zar", "sek", "nok", "dkk", "pln", "brl", "mxn", "pkr",
        "bdt", "lkr", "npr", "idr", "php", "vnd", "egp", "ngn", "kes", "czk", "huf", "ils"
    )

    /**
     * Every sign and word that names a currency, lower case. A word is only read as a currency when a
     * number touches it ("rs 500", "500 yen"), so ordinary text such as "yours" or "rupees are ..." is left alone.
     */
    private val SIGNS: Map<String, List<String>> = buildMap {
        // Symbols
        put("₹", listOf("INR")); put("€", listOf("EUR")); put("£", listOf("GBP"))
        put("₩", listOf("KRW")); put("₽", listOf("RUB")); put("₺", listOf("TRY")); put("₪", listOf("ILS"))
        put("₱", listOf("PHP")); put("₫", listOf("VND")); put("฿", listOf("THB")); put("₦", listOf("NGN"))
        put("₴", listOf("UAH")); put("৳", listOf("BDT")); put("円", listOf("JPY")); put("元", listOf("CNY"))
        put("¥", YEN); put("￥", YEN)
        put("$", DOLLARS)
        put("us$", listOf("USD")); put("ca$", listOf("CAD")); put("c$", listOf("CAD"))
        put("au$", listOf("AUD")); put("a$", listOf("AUD")); put("nz$", listOf("NZD"))
        put("hk$", listOf("HKD")); put("sg$", listOf("SGD")); put("s$", listOf("SGD")); put("r$", listOf("BRL"))
        put("cn¥", listOf("CNY")); put("jp¥", listOf("JPY"))
        // Words
        put("rs", RUPEES); put("rupee", RUPEES); put("rupees", RUPEES); put("rupaye", RUPEES)
        put("dollar", DOLLARS); put("dollars", DOLLARS); put("bucks", DOLLARS)
        put("euro", listOf("EUR")); put("euros", listOf("EUR"))
        put("pound", listOf("GBP")); put("pounds", listOf("GBP")); put("quid", listOf("GBP"))
        put("yen", listOf("JPY")); put("yuan", listOf("CNY")); put("renminbi", listOf("CNY")); put("rmb", listOf("CNY"))
        put("dirham", listOf("AED", "MAD")); put("dirhams", listOf("AED", "MAD"))
        put("riyal", listOf("SAR", "QAR")); put("riyals", listOf("SAR", "QAR"))
        put("baht", listOf("THB")); put("franc", listOf("CHF")); put("francs", listOf("CHF"))
        put("rupiah", listOf("IDR")); put("ringgit", listOf("MYR")); put("shekel", listOf("ILS")); put("shekels", listOf("ILS"))
        put("peso", listOf("MXN", "PHP", "ARS", "COP", "CLP")); put("pesos", listOf("MXN", "PHP", "ARS", "COP", "CLP"))
        // "US dollars", "Canadian dollars"...
        for ((adjective, code) in listOf(
            "us" to "USD", "american" to "USD", "canadian" to "CAD", "australian" to "AUD", "aussie" to "AUD",
            "singapore" to "SGD", "hong kong" to "HKD", "new zealand" to "NZD"
        )) {
            put("$adjective dollar", listOf(code)); put("$adjective dollars", listOf(code))
        }
        // Codes
        COMMON_CODES.forEach { put(it, listOf(it.uppercase(Locale.ROOT))) }
    }

    /** Single words that name a currency, for the spoken parser (it also needs them to skip over them). */
    val words: Set<String> = SIGNS.keys.filter { key -> key.none { !it.isLetter() } && !key.contains(' ') }.toSet()

    // Longest first, so "us$" is read before "$" and "us dollars" before "dollars"
    private fun alternationOf(keys: Collection<String>): String = keys
        .sortedByDescending { it.length }
        .joinToString("|") { key -> key.split(" ").joinToString("""\s+""") { Regex.escape(it) } }

    private val alternation: String = alternationOf(SIGNS.keys)

    // "2 pounds" on a grocery bill is a weight, not money: after a number only the clear signs count
    // ("pounds 5" and speech are still read as money, where the word comes first or the person said it)
    private val alternationAfterNumber: String = alternationOf(SIGNS.keys - setOf("pound", "pounds"))

    private const val NOT_LETTER_BEFORE = """(?<![\p{L}\p{N}])"""
    private const val NOT_LETTER_AFTER = """(?![\p{L}\p{N}])"""

    // sign, then the number: "Rs. 500", "USD 12.50", "€ 3"
    private val beforeNumber = Regex("""$NOT_LETTER_BEFORE($alternation)\.?\s*[-+]?\s*(?=\d)""", RegexOption.IGNORE_CASE)

    // the number, then the sign: "500 rs", "12.50 EUR", "500円"
    private val afterNumber = Regex("""(?<=\d)\s*($alternationAfterNumber)$NOT_LETTER_AFTER""", RegexOption.IGNORE_CASE)

    // the sign right at the end of some text (the number is on the next line): "credited with Rs"
    private val atEndOfText = Regex("""$NOT_LETTER_BEFORE($alternation)\.?\s*$""", RegexOption.IGNORE_CASE)

    // the sign just in front of a number position: used to find the sign of one particular amount
    private val justBeforeNumber = Regex("""$NOT_LETTER_BEFORE($alternation)\.?\s*[-+]?\s*$""", RegexOption.IGNORE_CASE)

    // Any other code the app supports, in CAPITALS only, next to a number ("QAR 40", "40 QAR")
    private val upperCodeBefore = Regex("""$NOT_LETTER_BEFORE([A-Z]{3})\s*[-+]?\s*(?=\d)""")
    private val upperCodeAfter = Regex("""(?<=\d)\s*([A-Z]{3})$NOT_LETTER_AFTER""")

    // Real currency codes that are also ordinary words or abbreviations on a receipt
    private val CLASHES = setOf("ALL", "TOP", "TRY", "MAD", "PEN", "SOS", "MOP", "CUP", "RUB", "BAM", "LAK", "BOB", "DOP")

    private fun lookup(sign: String): CurrencyMention? {
        val key = sign.lowercase(Locale.ROOT).trim().trimEnd('.').replace(Regex("""\s+"""), " ")
        return SIGNS[key]?.let { CurrencyMention(it) }
    }

    private fun upperCode(code: String): CurrencyMention? =
        if (code !in CLASHES && Currencies.isSupported(code)) CurrencyMention(listOf(code)) else null

    /** A single word or sign ("dollars", "usd", "¥") as a currency, or null. For one spoken word. */
    fun fromWord(word: String): CurrencyMention? = lookup(word)

    /**
     * The currency a text is about: the one mentioned next to the most numbers. When two are mentioned
     * equally often, the one that comes first wins ("USD 50 (INR 4,150)" is a dollar payment).
     * Null when no currency is named.
     */
    fun detect(text: String): CurrencyMention? {
        if (text.isBlank()) return null
        class Hit(val at: Int, val mention: CurrencyMention)
        val hits = ArrayList<Hit>()
        beforeNumber.findAll(text).forEach { m -> lookup(m.groupValues[1])?.let { hits.add(Hit(m.range.first, it)) } }
        afterNumber.findAll(text).forEach { m -> lookup(m.groupValues[1])?.let { hits.add(Hit(m.groups[1]!!.range.first, it)) } }
        upperCodeBefore.findAll(text).forEach { m ->
            if (m.groupValues[1].lowercase(Locale.ROOT) !in SIGNS) upperCode(m.groupValues[1])?.let { hits.add(Hit(m.range.first, it)) }
        }
        upperCodeAfter.findAll(text).forEach { m ->
            if (m.groupValues[1].lowercase(Locale.ROOT) !in SIGNS) upperCode(m.groupValues[1])?.let { hits.add(Hit(m.groups[1]!!.range.first, it)) }
        }
        if (hits.isEmpty()) return null
        val byCandidates = hits.groupBy { it.mention.candidates }
        return byCandidates.values
            .maxWithOrNull(compareBy<List<Hit>>({ it.size }, { -it.minOf { h -> h.at } }))!!
            .first().mention
    }

    /** The currency sign written right at the end of [text] ("... credited with Rs"), or null. */
    fun atEnd(text: String): CurrencyMention? =
        atEndOfText.find(text.trimEnd())?.let { lookup(it.groupValues[1]) }

    /** The currency sign written just before position [numberStart] of [text] (where an amount begins), or null. */
    fun before(text: String, numberStart: Int): CurrencyMention? {
        if (numberStart <= 0 || numberStart > text.length) return null
        val head = text.substring(0, numberStart)
        justBeforeNumber.find(head)?.let { m -> lookup(m.groupValues[1])?.let { return it } }
        return null
    }

    /** The sign written right after the number that ends at [numberEnd] (exclusive) of [text], or null ("500 rs", "12 EUR"). */
    fun after(text: String, numberEnd: Int): CurrencyMention? {
        if (numberEnd < 0 || numberEnd >= text.length) return null
        val tail = text.substring(numberEnd)
        val m = Regex("""^\s*($alternationAfterNumber)$NOT_LETTER_AFTER""", RegexOption.IGNORE_CASE).find(tail) ?: return null
        return lookup(m.groupValues[1])
    }
}

/**
 * What to do with the accounts when a text names a currency.
 * - [Keep]: the form already is in that currency (or the currency can not be used): nothing changes.
 * - [UseAccount]: an account in that currency exists: switch the form to it.
 * - [NeedAccount]: no account has it yet: offer to make one in that currency.
 */
sealed interface CurrencyDecision {
    object Keep : CurrencyDecision
    data class UseAccount(val accountId: Long) : CurrencyDecision
    data class NeedAccount(val code: String) : CurrencyDecision
}

object CurrencyChoice {

    /**
     * Settles a mention to ONE currency code. An exact mention is itself. For a doubtful one ("$", "¥", "Rs")
     * the first candidate the user already works in wins: the current account's currency, then the app's
     * default currency, then any other account's; with none of those, the usual reading (USD for "$").
     */
    fun resolve(mention: CurrencyMention, currentCurrency: String?, appDefault: String, accountCurrencies: List<String>): String {
        if (mention.isExact) return mention.primary
        val preferred = listOfNotNull(currentCurrency, appDefault) + accountCurrencies
        return preferred.firstOrNull { it in mention.candidates } ?: mention.primary
    }

    /**
     * @param currentAccountId the account the form uses now (null: unknown)
     * @param preferredAccountId the user's default account: used when several accounts share the currency
     */
    fun decide(
        mention: CurrencyMention,
        accounts: List<AccountSummary>,
        currentAccountId: Long?,
        appDefault: String,
        preferredAccountId: Long? = null
    ): CurrencyDecision {
        if (accounts.isEmpty()) return CurrencyDecision.Keep
        val codeOf = { a: AccountSummary -> Currencies.clean(a.currency) }
        val current = accounts.firstOrNull { it.id == currentAccountId }
        val currentCode = current?.let(codeOf)
        val code = resolve(mention, currentCode, appDefault, accounts.map(codeOf))
        if (code == currentCode) return CurrencyDecision.Keep
        val matching = accounts.filter { codeOf(it) == code }
        if (matching.isNotEmpty()) {
            return CurrencyDecision.UseAccount((matching.firstOrNull { it.id == preferredAccountId } ?: matching.first()).id)
        }
        // No account has it: only a currency the app can show can get one
        return if (Currencies.isSupported(code)) CurrencyDecision.NeedAccount(code) else CurrencyDecision.Keep
    }

    /** One short line for the note above the form, or null when nothing changed. */
    fun note(decision: CurrencyDecision, code: String, accountName: String? = null): String? = when (decision) {
        is CurrencyDecision.Keep -> null
        is CurrencyDecision.UseAccount -> "Currency $code found in the text: switched to ${accountName ?: "the $code account"}."
        is CurrencyDecision.NeedAccount -> "Currency $code found in the text, but you have no $code account yet."
    }
}
