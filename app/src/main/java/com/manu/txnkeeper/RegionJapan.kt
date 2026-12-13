package com.manu.txnkeeper

/**
 * Japan: 合計 totals, 2019年7月18日 / 2019/11/ 9 dates, 現金 / クレジット payment, yen.
 * Receipts (レシート / 領収書) print yen with no decimals, and OCR often writes the thousands mark as a dot ("¥1.617").
 */
object JapanRules : RegionRules {
    override val name = "Japan"

    private val hasJapanese = Regex("""[぀-ヿ一-鿿]""")
    private val hasKana = Regex("""[぀-ヿ]""")

    // ---------------------------------------------------------------- total

    private val figure = Regex("""\d{1,3}(?:[,，.]\d{3})+|\d+""")

    // Most reliable first. OCR sometimes loses a character: 合計 -> 合 or 言十.
    private val totalLabels: List<Regex> = listOf(
        Regex("""総?合\s*計|合\s*言十|言十|税込\s*合?計|お?会計|お買上(?:げ)?(?:計|金額|合計)?|領収金額|ご?請求(?:金額|額)|概算金額(?:[（(][^）)]*[）)])?"""),
        Regex("""現金計|現金支払|クレジット計?|支払"""),
        Regex("""合(?=\s+[¥￥])""")
    )

    override fun total(lines: List<OcrLine>): Double? {
        if (lines.none { hasJapanese.containsMatchIn(it.text) }) return null
        for (label in totalLabels) {
            RegionText.figureAfter(lines, label, figure, RegionText::wholeNumber)?.let { return it }
        }
        return null
    }

    // ----------------------------------------------------------------- date

    private val kanjiDate = Regex("""(\d{4})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*日""")
    private val eraDate = Regex("""(平成|令和)\s*(\d{1,2})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*日""")
    // 2019/11/ 9(土): OCR leaves a space inside the date
    private val slashDate = Regex("""(?<!\d)(20\d{2})\s*[/.\-]\s*(\d{1,2})\s*[/.\-]\s*(\d{1,2})(?!\d)""")

    override fun date(text: String, build: (Int, Int, Int) -> Long?): Long? {
        if (!hasJapanese.containsMatchIn(text)) return null
        kanjiDate.findAll(text).forEach { m ->
            build(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let { return it }
        }
        eraDate.findAll(text).forEach { m ->
            val n = m.groupValues[2].toInt()
            val year = if (m.groupValues[1] == "令和") 2018 + n else 1988 + n
            build(m.groupValues[4].toInt(), m.groupValues[3].toInt(), year)?.let { return it }
        }
        slashDate.findAll(text).forEach { m ->
            build(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let { return it }
        }
        return null
    }

    // -------------------------------------------------------------- payment

    private val card = Regex("""クレジット|ｸﾚｼﾞｯﾄ""")
    private val cash = Regex("""現金|現計""")

    override fun payment(lower: String): String? = when {
        card.containsMatchIn(lower) -> "CARD"
        cash.containsMatchIn(lower) -> "CASH"
        else -> null
    }

    // ------------------------------------------------------------- currency

    /** Yen or yuan: kana only appears in Japanese, so it settles the "¥" doubt. */
    override fun currency(text: String, found: CurrencyMention?): CurrencyMention? =
        if (found != null && "JPY" in found.candidates && hasKana.containsMatchIn(text))
            CurrencyMention(listOf("JPY")) else found
}
