package app.lifeos.domain

/** One recognised word and its box on the page (pixels). */
data class OcrWord(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int, val lineStart: Boolean = false) {
    val cx get() = (left + right) / 2
    val cy get() = (top + bottom) / 2
}

/**
 * Bank apps print amounts in thin red/green digits inside right-to-left Hebrew rows. Tesseract's Hebrew model
 * drops most of those digits, while its English model reads them well (and the Hebrew as nonsense).
 * So the page is read twice: rows, dates and amounts come from the English pass, the description from the
 * Hebrew words that sit in the same row. The result is one plain line per row: "date description amount balance".
 */
object OcrLayout {
    private val MONEY = Regex("""^[^\d-]*(-?(?:\d{1,3}(?:,\d{3})+|\d+)\.\d{2}-?)[^\d]*$""")
    // OCR variants of 21.12.2026: "2112.2026", "20:12.2026", "08-12-2026", "21,12.2026"
    private val DATE = Regex("""(?<![\d.])(\d{1,2})[.:,\-/]{0,2}(\d{1,2})[.:,\-/]{1,2}(20\d{2})(?!\d)""")
    private val HEB = Regex("[\u05D0-\u05EA]")
    private val LATIN_WORD = Regex("""^[A-Za-z][A-Za-z'&.\-]{1,}$""")

    private class Row(val words: List<OcrWord>) {
        val top = words.minOf { it.top }; val bottom = words.maxOf { it.bottom }
        val date = words.firstNotNullOfOrNull { w -> DATE.find(w.text)?.let { w to it } }
        val money = words.mapNotNull { w -> MONEY.find(w.text)?.let { w to it.groupValues[1] } }
            .filter { (w, _) -> date == null || w !== date.first }
    }

    fun merge(eng: List<OcrWord>, heb: List<OcrWord>): String {
        // Group the English words into rows.
        val lines = ArrayList<MutableList<OcrWord>>()
        for (w in eng) {
            if (w.text.isBlank()) continue
            if (w.lineStart || lines.isEmpty()) lines += mutableListOf(w) else lines.last() += w
        }
        val rows = lines.map { Row(it) }.filter { it.money.isNotEmpty() }
        if (rows.isEmpty()) return ""
        // Where the running balance is printed: the leftmost amount on rows that show two.
        val twoCol = rows.filter { it.money.size >= 2 }
        val balanceX = twoCol.map { r -> r.money.minOf { it.first.right } }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
        val tolerance = (rows.maxOf { r -> r.words.maxOf { it.right } } / 25).coerceAtLeast(20)
        val out = StringBuilder()
        for ((i, row) in rows.withIndex()) {
            // A row's band runs down to the next row, so a description wrapped onto a second line stays with it.
            val h = row.bottom - row.top
            val bandTop = row.top - h / 3
            val bandBottom = rows.getOrNull(i + 1)?.top?.minus(h / 3) ?: (row.bottom + 2 * h)
            val amountsEdge = row.money.maxOf { it.first.right }
            val dateBox = row.date?.first
            val desc = heb.filter { w ->
                w.cy in bandTop until bandBottom && w.cx > amountsEdge &&
                    (dateBox == null || w.right < dateBox.left || w.left > dateBox.right) &&
                    !w.text.contains('₪') && MONEY.find(w.text) == null && DATE.find(w.text) == null &&
                    (HEB.containsMatchIn(w.text) || LATIN_WORD.matches(w.text) || Regex("""^\d{2,4}$""").matches(w.text))
            }
                // Reading order: line by line, right to left.
                .sortedWith(compareBy<OcrWord> { (it.cy - bandTop) / h.coerceAtLeast(1) }.thenByDescending { it.right })
                .joinToString(" ") { it.text.trim('|', '[', ']', '(', ')', '_', '~', '—') }
            val date = row.date?.second?.let { m ->
                val (d, mo, y) = m.destructured
                "${d.padStart(2, '0')}.${mo.padStart(2, '0')}.$y"
            }.orEmpty()
            // Right to left: the movement comes before the running balance.
            var amounts = row.money.sortedByDescending { it.first.right }.joinToString(" ") { it.second }
            // Only the balance was read (the amount itself was lost): "0.00" asks for it to be worked out from
            // the balances around it.
            if (row.money.size == 1 && balanceX != null && twoCol.size * 2 >= rows.size &&
                kotlin.math.abs(row.money[0].first.right - balanceX) <= tolerance) amounts = "0.00 $amounts"
            out.append(listOf(date, desc, amounts).filter { it.isNotBlank() }.joinToString(" ")).append('\n')
        }
        return out.toString()
    }
}
