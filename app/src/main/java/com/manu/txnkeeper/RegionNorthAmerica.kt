package com.manu.txnkeeper

/**
 * United States / Canada: "Subtotal, tax, TOTAL" slips, "$" amounts, street addresses at the top.
 */
object NorthAmericaRules : RegionRules {
    override val name = "North America"

    private val subtotalLine = Regex("""(?i)^\W*(?:sub\s*-?\s*total|net\s*total)\W*\$\s*([0-9][0-9,]*\.[0-9]{2})\s*$""")
    private val plainTotalLine = Regex("""(?i)^\W*total\s*:?\s*\$\s*([0-9][0-9,]*\.[0-9]{2})\s*$""")

    private fun money(raw: String) = raw.replace(",", "").toDoubleOrNull()

    /**
     * "Subtotal $14.77 / Tax $1.26 / Total $16.03": the plain TOTAL line that follows a subtotal (or "Net Total")
     * by a few lines, and is bigger by tax and tip only, is the amount paid. Beats "Net Total" and item prices.
     */
    override fun total(lines: List<OcrLine>): Double? {
        var found: Double? = null
        lines.forEachIndexed { i, line ->
            val total = plainTotalLine.find(line.text)?.let { money(it.groupValues[1]) } ?: return@forEachIndexed
            for (j in (i - 5).coerceAtLeast(0) until i) {
                val sub = subtotalLine.find(lines[j].text)?.let { money(it.groupValues[1]) } ?: continue
                if (total > sub && total <= sub * 1.5) { found = total; break }
            }
        }
        return found
    }

    // "City, State ZIP", "123 Main Street", "Suite 915", "NY 10014": an address, not a shop name
    private val address = Regex(
        """(?i)(?:\b[A-Z]{2}\s*\d{5}(?:-\d{4})?\b|\bcity,?\s*state\b|\b\d+\s+[a-z]+(?:\s+[a-z]+)?\s+(?:st|street|rd|road|ave|avenue|blvd|boulevard|ln|lane|dr|drive|way|plaza|pkwy|hwy)\b\.?|\b(?:suite|ste|unit)\s*#?\s*\w+\b|\b\d{6}\b)"""
    )

    override fun notATitle(line: String): Boolean = address.containsMatchIn(line)
}
