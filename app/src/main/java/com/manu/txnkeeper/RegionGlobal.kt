package com.manu.txnkeeper

/** Things that mislead the parser in every country. Nothing here reads a total or a date. */
object GlobalRules : RegionRules {
    override val name = "Global"

    // "chance to win $1,000", "survey", "prizes": a big number that is an advert, not the bill
    private val promo = Regex("""\b(win|chances?|sweepstakes?|prizes?|giveaway|survey|enter to win|lottery)\b""")

    // Tax-only totals: "IMPU TOTAL $0.77", "Total Tax 5.00", "TOTAL TVA 29.74", "Total IVA"
    private val taxTotal = Regex(
        """(?:impu\w*|tax|iva|vat|gst|mwst|tva|steuer)\s*total|total\s*(?:tax|impu\w*|iva|vat|gst|mwst|tva|steuer)\b"""
    )

    fun penalty(lowerLine: String): Double {
        var p = 0.0
        if (promo.containsMatchIn(lowerLine)) p += 6.0
        if (taxTotal.containsMatchIn(lowerLine)) p += 3.5
        return p
    }

    // Lines that are not a shop name wherever you are: tax numbers, column headings, sign-offs, slogans
    private val notATitleWords = Regex(
        """(?i)\b(pan\s*(?:no|number)?|gstin|gst\s*no|hsn|sac|items?\s*ordered|sub\s*-?\s*total|total|delivery|table|entered|visit|again|come\s*again|qty|description|price|amount)\b"""
    )

    override fun notATitle(line: String): Boolean = notATitleWords.containsMatchIn(line)

    /** Slogans glued to a name: "Walmart Save money. Live better." -> "Walmart". */
    val taglineTail = Regex("""(?i)\s+(?:save\s+money|live\s+better|thank\s+you|welcome\s+to|come\s+again)\b.*$""")
}
