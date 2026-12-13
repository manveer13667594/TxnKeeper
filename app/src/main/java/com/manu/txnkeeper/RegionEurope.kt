package com.manu.txnkeeper

/**
 * Europe: German, French, Spanish and Italian receipts. Decimal comma ("9,35 €"), their words for the
 * amount to pay, and cash / card words. (English-language totals stay in TransactionParser.)
 */
object EuropeRules : RegionRules {
    override val name = "Europe"

    private val figure = Regex("""\d{1,3}(?:[.\s]\d{3})+,\d{2}|\d+,\d{2}|\d{1,3}(?:,\d{3})+\.\d{2}|\d+\.\d{2}""")

    // Words for the final amount to pay. OCR slips such as "Tota)" for "Total" are allowed in the French one.
    private val totalLabels = Regex(
        // German
        """(?i)zahlbetrag|gesamtbetrag|gesamtsumme|endsumme|endbetrag|rechnungsbetrag|bruttobetrag|zu\s*zahlen|(?<![a-zäöüß])summe\b""" +
            // French
            """|tota[l)1]\s*\(?\s*tva\s*incl\.?\)?|total\s*ttc|net\s*[àa]\s*payer|(?<![a-z])[àa]\s*payer|montant\s*(?:ttc|total|[àa]\s*payer)""" +
            // Spanish
            """|total\s*a\s*pagar|importe\s*total|total\s*factura""" +
            // Italian
            """|totale\s*complessivo|importo\s*pagato|da\s*pagare"""
    )

    // A "Summe" line that is really a tax or net line
    private val notTheTotal = Regex("""mwst|ust\b|steuer|netto|tva\s*[a-z]?\s*\d|iva|impuest""")

    override fun total(lines: List<OcrLine>): Double? =
        RegionText.figureAfter(lines, totalLabels, figure, RegionText::decimal, skipLine = notTheTotal)

    // -------------------------------------------------------------- payment

    private val cash = Regex("""barzahlung|bargeld|efectivo|esp[èe]ces|contanti|contante|contado""")
    private val card = Regex("""ec[- ]?karte|girocard|kartenzahlung|carte\s*bancaire|\bcb\s*(?:auto|sans)|tarjeta|bancomat|carta\s*di\s*credito""")

    override fun payment(lower: String): String? = when {
        cash.containsMatchIn(lower) -> "CASH"
        card.containsMatchIn(lower) -> "CARD"
        else -> null
    }
}
