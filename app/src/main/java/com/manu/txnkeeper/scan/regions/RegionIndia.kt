package com.manu.txnkeeper

/**
 * India: petrol-pump slips ("Amount(Rs) :01000.00", "Sale 4516.14", "AMOUNT: 580 INR"), "Net To Pay",
 * a bill that prints "Total 1 198.00" (quantity, then amount), and the hints that make a bare "Rs" mean INR.
 * Everything else about Indian receipts and UPI screens is in TransactionParser.
 */
object IndiaRules : RegionRules {
    override val name = "India"

    private val whole = Regex("""[0-9][0-9,]*(?:\.[0-9]{1,2})?""")

    private fun read(raw: String): Double? = raw.replace(",", "").toDoubleOrNull()?.takeIf { it > 0 }

    // Pump slips: the OCR often loses the start of the word, so "(Rs)" followed by the figure is enough
    private val pumpAmount = Regex("""(?i)\(rs\)\s*[:：]\s*0*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    private val pumpSale = Regex("""(?im)^\s*sale\s*[:：]?\s*0*([0-9][0-9,]*\.[0-9]{1,2})\s*$""")
    private val amountThenCode = Regex("""(?i)\bamount\s*[:：]?\s*0*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:inr|rs\.?)\b""")
    private val netToPay = Regex("""(?i)\bnet\s*to\s*pay\b[\s:：.\-]*(?:₹|rs\.?|inr)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    // "TL  .297.00" (Hong Kong / Indian restaurant slips): TL = total
    private val tl = Regex("""(?im)^\s*tl\s*[:.\-]*\s*([0-9][0-9,]*\.[0-9]{2})\s*$""")
    // "Total  1  198.00": quantity first, then the amount
    private val totalQtyAmount = Regex("""(?im)^\s*total\s+\d{1,2}\s+([0-9][0-9,]*\.[0-9]{2})\s*$""")

    override fun total(lines: List<OcrLine>): Double? {
        val text = lines.joinToString("\n") { it.text }
        for (rx in listOf(pumpAmount, pumpSale, amountThenCode, netToPay, tl, totalQtyAmount)) {
            rx.find(text)?.let { m -> read(m.groupValues[1])?.let { return it } }
        }
        return null
    }

    // ------------------------------------------------------------- currency

    // Words only an Indian bill or payment app prints: they make "Rs" (INR / PKR / NPR / LKR) mean INR
    private val indianCue = Regex("""(?i)\b(upi|gstin|cgst|sgst|igst|ifsc|fssai|phonepe|paytm|gpay|google\s*pay|bhim)\b""")

    override fun currency(text: String, found: CurrencyMention?): CurrencyMention? =
        // A stray "€" or "$" in the text does not make a UPI payment foreign: the Indian cue wins.
        if (found != null && indianCue.containsMatchIn(text)) CurrencyMention(listOf("INR")) else found

    override fun notATitle(line: String): Boolean = Regex("""(?i)\b(pan|gstin|hsn|fssai|tin)\b\s*[:.#\-]?\s*\w*\d""").containsMatchIn(line)
}
