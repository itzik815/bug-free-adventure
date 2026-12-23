package app.lifeos.domain

import java.time.LocalDate
import java.time.YearMonth

/** One movement read from a bank or credit-card statement. [agorot] is always positive. */
data class StatementLine(
    val date: LocalDate?,
    val description: String,
    val agorot: Long,
    val income: Boolean,
    val category: String = if (income) Statement.incomeCategory(description) else Assistant.categoryOf(description),
    /** Money moved between the user's own accounts (savings deposit / withdrawal): neither income nor expense. */
    val internal: Boolean = Statement.isInternal(description),
)

/** Income and expenses of one calendar month inside a longer statement. */
data class MonthTotals(val month: YearMonth, val income: Long, val expenses: Long) { val net get() = income - expenses }

data class StatementResult(
    val lines: List<StatementLine>,
    /** Totals printed on the statement itself ("סה״כ חובה" …), when found. Used to cross-check. */
    val reportedIncome: Long? = null,
    val reportedExpenses: Long? = null,
    val source: String = "",
) {
    private val counted get() = lines.filter { !it.internal }
    val income get() = counted.filter { it.income }.sumOf { it.agorot }
    val expenses get() = counted.filter { !it.income }.sumOf { it.agorot }
    /** Savings deposits and withdrawals, shown apart and left out of the totals. */
    val internalIn get() = lines.filter { it.internal && it.income }.sumOf { it.agorot }
    val internalOut get() = lines.filter { it.internal && !it.income }.sumOf { it.agorot }
    /**
     * Whether the totals printed on the statement agree with the lines read (within ₪1). A card statement's
     * "סה״כ לחיוב" is after refunds, so it may match expenses minus income instead.
     */
    fun matchesReported(): Boolean {
        fun near(a: Long, b: Long) = kotlin.math.abs(a - b) <= 100
        val inOk = reportedIncome?.let { near(it, income) } ?: true
        val outOk = reportedExpenses?.let { near(it, expenses) || near(it, expenses - income) } ?: true
        return inOk && outOk
    }
    val firstDate get() = lines.mapNotNull { it.date }.minOrNull()
    val lastDate get() = lines.mapNotNull { it.date }.maxOrNull()
    /** One entry per calendar month, oldest first; more than one means a statement covering several months. */
    val months: List<MonthTotals> get() = counted.filter { it.date != null }.groupBy { YearMonth.from(it.date!!) }.toSortedMap()
        .map { (m, ls) -> MonthTotals(m, ls.filter { it.income }.sumOf { it.agorot }, ls.filter { !it.income }.sumOf { it.agorot }) }
    val net get() = income - expenses
    /** The month most lines belong to. */
    val month: YearMonth? get() = lines.mapNotNull { it.date?.let(YearMonth::from) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    val byCategory: List<Pair<String, Long>> get() =
        counted.filter { !it.income }.groupBy { it.category }.map { (k, v) -> k to v.sumOf { it.agorot } }.sortedByDescending { it.second }

    /** Fixed movements that will most likely repeat next month: salary, standing orders, bills, subscriptions. */
    val expectedNext: List<StatementLine> get() = counted.filter { Statement.RECURRING.containsMatchIn(it.description) }
    val expectedIncome get() = expectedNext.filter { it.income }.sumOf { it.agorot }
    val expectedExpenses get() = expectedNext.filter { !it.income }.sumOf { it.agorot }
}

/**
 * Reads bank / credit-card statements: tables exported from the bank site (Excel, CSV) and text
 * recognised from a photo or PDF. Everything runs on the phone.
 */
object Statement {
    internal val RECURRING = Regex("""הוראת קבע|הו"ק|הו״ק|משכורת|שכר עבודה|ביטוח|משכנתא|הלוואה|ארנונה|חברת החשמל|חשמל|תאגיד מים|מי |גז|פרטנר|סלקום|פלאפון|הוט|HOT|yes|בזק|ועד בית|שכר דירה|שכירות|קצבה|ביטוח לאומי|קופת חולים|מכבי|כללית|מאוחדת|לאומית|נטפליקס|netflix|spotify|ספוטיפיי|גן |חוג|שכר לימוד|מנוי""", RegexOption.IGNORE_CASE)

    private val INCOME_HINT = Regex("""משכורת|שכר|זיכוי|הפקדה|העברה מ|העברה נכנסת|החזר|ביטוח לאומי|קצבה|מענק|ריבית זכות|דיבידנד|bit מ|ביט מ|פייבוקס מ|קבלה מ""", RegexOption.IGNORE_CASE)

    // "נטו חסכון" is a supermarket, so the word alone is not enough.
    private val INTERNAL = Regex("""(?:ל|מ|הפקדה ל|משיכה מ|העברה ל|העברה מ)(?:חיסכון|חסכון|פיקדון|פקדון)|פק"ם|פיקדון|פקדון|חיסכון חודשי|קופת חיסכון""")
    fun isInternal(d: String) = INTERNAL.containsMatchIn(d)

    fun incomeCategory(d: String): String = when {
        Regex("משכורת|שכר").containsMatchIn(d) -> "משכורת"
        Regex("החזר|זיכוי").containsMatchIn(d) -> "החזרים"
        else -> "אחר"
    }

    // ---------- amounts and dates ----------

    private val AMOUNT = Regex("""(?<![\d/.])(\(?)(-?)\s?₪?\s?(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{1,2}))?\s?₪?(-?)(\)?)(?![\d/])""")

    /** "1,234.50", "-45", "45.00-", "(45.00)", "₪ 45" → signed agorot. */
    fun amount(raw: String): Long? {
        val t = raw.trim().replace('\u00A0', ' ').replace(Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069]"), "")
            .replace("ש\"ח", "").replace("ש״ח", "").replace("NIS", "", ignoreCase = true).replace("ILS", "", ignoreCase = true).trim()
        if (t.isEmpty()) return null
        // Spreadsheet numbers can carry float noise: "125.90000000000001".
        if (Regex("""-?\d+\.\d{3,}""").matches(t)) return t.toDoubleOrNull()?.let { Math.round(it * 100) }
        val m = AMOUNT.matchEntire(t) ?: return null
        val whole = m.groupValues[3].replace(",", "").toLongOrNull() ?: return null
        val frac = m.groupValues[4].padEnd(2, '0').ifEmpty { "00" }.toLong()
        val neg = m.groupValues[2] == "-" || m.groupValues[5] == "-" || (m.groupValues[1] == "(" && m.groupValues[6] == ")")
        val v = whole * 100 + frac
        return if (neg) -v else v
    }

    private val DATE = Regex("""(?<!\d)(\d{1,2})[./-](\d{1,2})[./-](\d{2}|\d{4})(?!\d)|(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")

    fun date(raw: String): LocalDate? {
        val t = raw.trim()
        // Excel stores dates as days since 1899-12-30.
        t.toDoubleOrNull()?.let { n -> if (n in 30000.0..60000.0) return LocalDate.of(1899, 12, 30).plusDays(n.toLong()) }
        val m = DATE.find(t) ?: return null
        return runCatching {
            if (m.groupValues[4].isNotEmpty()) LocalDate.of(m.groupValues[4].toInt(), m.groupValues[5].toInt(), m.groupValues[6].toInt())
            else {
                val y = m.groupValues[3].toInt().let { if (it < 100) 2000 + it else it }
                LocalDate.of(y, m.groupValues[2].toInt(), m.groupValues[1].toInt())
            }
        }.getOrNull()
    }

    private fun clean(s: String) = s.replace(Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069]"), "").replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

    // ---------- tables (Excel / CSV / HTML) ----------

    private enum class Col { DATE, DESC, DEBIT, CREDIT, AMOUNT, BALANCE }

    private fun role(h: String): Col? {
        val x = clean(h).replace("\"", "").replace("״", "")
        return when {
            Regex("יתרה|balance", RegexOption.IGNORE_CASE).containsMatchIn(x) -> Col.BALANCE
            Regex("^תאריך|תאריך (עסקה|ערך|פעולה|רכישה)|^date", RegexOption.IGNORE_CASE).containsMatchIn(x) && !x.contains("חיוב") -> Col.DATE
            Regex("זכות|זיכוי|הפקדה|הכנסה|credit", RegexOption.IGNORE_CASE).containsMatchIn(x) -> Col.CREDIT
            Regex("^חובה|בחובה|^חיוב$|משיכה|הוצאה|debit", RegexOption.IGNORE_CASE).containsMatchIn(x) -> Col.DEBIT
            Regex("סכום|amount|₪", RegexOption.IGNORE_CASE).containsMatchIn(x) -> Col.AMOUNT
            Regex("תיאור|פרטים|בית ה?עסק|שם|הפעולה|פעולה|description|merchant", RegexOption.IGNORE_CASE).containsMatchIn(x) -> Col.DESC
            else -> null
        }
    }

    private val TOTAL_ROW = Regex("""סה"?״?כ|סך הכל|סך הכול|total""", RegexOption.IGNORE_CASE)

    /** Rows of cells from a spreadsheet or CSV. Finds the header row by its Hebrew/English titles. */
    fun fromTable(rows: List<List<String>>, source: String = "טבלה"): StatementResult? {
        val headerAt = rows.indexOfFirst { r ->
            val roles = r.mapNotNull(::role).toSet()
            Col.DATE in roles && (Col.DEBIT in roles || Col.CREDIT in roles || Col.AMOUNT in roles)
        }
        if (headerAt < 0) return null
        val header = rows[headerAt]
        val cols = HashMap<Col, Int>()
        header.forEachIndexed { i, h ->
            val r = role(h) ?: return@forEachIndexed
            // The first column of each kind wins, except an amount column called "סכום חיוב" beats "סכום עסקה".
            if (r !in cols || (r == Col.AMOUNT && h.contains("חיוב"))) cols[r] = i
        }
        val amountHeader = cols[Col.AMOUNT]?.let { clean(header[it]) }.orEmpty()
        val dataRows = rows.drop(headerAt + 1)
        // A single amount column: on card statements a positive number is a charge; on bank exports a negative one is.
        val cardStyle = Col.AMOUNT in cols && (amountHeader.contains("חיוב") || amountHeader.contains("עסקה") ||
            dataRows.mapNotNull { r -> r.getOrNull(cols[Col.AMOUNT]!!)?.let(::amount) }.none { it < 0 })

        val out = ArrayList<StatementLine>()
        var repIn: Long? = null; var repOut: Long? = null
        for (r in dataRows) {
            fun cell(c: Col) = cols[c]?.let { r.getOrNull(it) }?.let(::clean).orEmpty()
            val desc = cell(Col.DESC).ifEmpty { r.map(::clean).filter { it.isNotEmpty() && amount(it) == null && date(it) == null }.joinToString(" ").take(60) }
            val d = date(cell(Col.DATE))
            val debit = amount(cell(Col.DEBIT))?.let { kotlin.math.abs(it) }?.takeIf { it > 0 }
            val credit = amount(cell(Col.CREDIT))?.let { kotlin.math.abs(it) }?.takeIf { it > 0 }
            val signed = amount(cell(Col.AMOUNT))
            if (d == null) {
                if (r.any { TOTAL_ROW.containsMatchIn(it) }) { debit?.let { repOut = it }; credit?.let { repIn = it }; if (debit == null && credit == null && signed != null) repOut = kotlin.math.abs(signed) }
                continue
            }
            when {
                debit != null -> out += StatementLine(d, desc, debit, income = false)
                credit != null -> out += StatementLine(d, desc, credit, income = true)
                signed != null && signed != 0L -> {
                    val income = if (cardStyle) signed < 0 else signed > 0
                    out += StatementLine(d, desc, kotlin.math.abs(signed), income)
                }
            }
        }
        return if (out.isEmpty()) null else StatementResult(out, repIn, repOut, source)
    }

    /** CSV / TSV with quotes; detects the separator. */
    fun csv(text: String): List<List<String>> {
        val body = text.removePrefix("\uFEFF")
        val first = body.lineSequence().take(15).joinToString("\n")
        val sep = listOf('\t', ';', ',').maxByOrNull { c -> first.count { it == c } } ?: ','
        val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val cell = StringBuilder(); var q = false
        var i = 0
        while (i < body.length) {
            val ch = body[i]
            when {
                q && ch == '"' && i + 1 < body.length && body[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' && (q || cell.isEmpty()) -> q = !q
                !q && ch == sep -> { row += cell.toString(); cell.clear() }
                !q && (ch == '\n' || ch == '\r') -> {
                    if (ch == '\r' && i + 1 < body.length && body[i + 1] == '\n') i++
                    row += cell.toString(); cell.clear(); rows += row; row = ArrayList()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    /** "Excel" files that some banks export are really HTML tables. */
    fun htmlTable(html: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAll(html).forEach { tr ->
            rows += Regex("<t[dh][^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAll(tr.groupValues[1])
                .map { unescape(it.groupValues[1].replace(Regex("<[^>]+>"), " ")) }.toList()
        }
        return rows
    }

    internal fun unescape(s: String) = s.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }.replace("&amp;", "&")

    // ---------- text from OCR ----------

    // Amounts always carry agorot ("125.90"). OCR often glues neighbouring columns ("325.404,674.60"),
    // so no look-behind: matches are taken one after another.
    private val MONEY_IN_TEXT = Regex("""(?:(?<=^|\s)-)?(?:\d{1,3}(?:,\d{3})+|\d+)\.\d{2}(?:-(?!\d))?""")
    private val BALANCE_LINE = Regex("""יתרת פתיחה|יתרה קודמת|יתרת סגירה|יתרה לסוף|יתרה בתחילת|יתרה בסוף|העברה מדף קודם""")
    private val TOTAL = Regex("""סה"?״?כ|סה'כ|סך הכו?ל|סיכום""")
    private val TOTAL_IN = Regex("""זכות|זיכויים|הכנסות|הפקדות""")
    private val TOTAL_OUT = Regex("""חובה|חיובים|הוצאות|משיכות|לחיוב""")

    /**
     * Text recognised from a photo/PDF of a statement. Each movement line has a date and an amount with agorot
     * ("125.90"). When the line also shows the running balance, the change in balance tells debit from credit;
     * otherwise the wording does (משכורת, זיכוי … = income).
     */
    fun fromText(text: String, source: String = "תמונה"): StatementResult? {
        data class Raw(val date: LocalDate, val desc: String, val amounts: List<Long>, val balanceOnly: Boolean = false)
        val raws = ArrayList<Raw>()
        var repIn: Long? = null; var repOut: Long? = null
        for (line0 in text.lines()) {
            val line = clean(line0)
            if (line.isEmpty()) continue
            val amounts = MONEY_IN_TEXT.findAll(line.replace(DATE, " ")).mapNotNull { amount(it.value) }.toList()
            if (TOTAL.containsMatchIn(line) && amounts.isNotEmpty()) {
                if (TOTAL_IN.containsMatchIn(line)) repIn = kotlin.math.abs(amounts.first())
                else if (TOTAL_OUT.containsMatchIn(line)) repOut = kotlin.math.abs(amounts.first())
                continue
            }
            val d = DATE.find(line)?.value?.let(::date)
            if (amounts.isEmpty()) continue
            if (BALANCE_LINE.containsMatchIn(line)) {
                // Not a movement, but its balance is the starting point for the next line.
                raws += Raw(d ?: LocalDate.MIN, "", listOf(amounts.last(), amounts.last()), balanceOnly = true); continue
            }
            // A row whose date OCR mangled still has its amount and balance: it belongs to the date above it.
            val prev = raws.lastOrNull { !it.balanceOnly && it.date != LocalDate.MIN }
            val day = d ?: prev?.date?.takeIf { amounts.size >= 2 } ?: continue
            val desc = line.replace(DATE, " ").replace(MONEY_IN_TEXT, " ").replace(Regex("""\b\d{4,}\b"""), " ")
                .replace(Regex("""[|_~=*•]+"""), " ").replace(Regex("\\s+"), " ").trim().take(60)
            // Overlapping screenshots repeat rows; the running balance makes a repeat certain.
            if (amounts.size >= 2 && raws.any { !it.balanceOnly && it.date == day && it.amounts == amounts }) continue
            raws += Raw(day, desc, amounts)
        }
        if (raws.none { !it.balanceOnly }) return null

        // Running balance: the last amount on a line that has two or more.
        val withBalance = raws.count { it.amounts.size >= 2 }
        val signs: List<Boolean?> = if (withBalance >= raws.size * 0.6 && raws.size >= 2) {
            fun score(order: List<Int>): Pair<Int, Map<Int, Boolean>> {
                var ok = 0; val m = HashMap<Int, Boolean>()
                for (k in 1 until order.size) {
                    val prev = raws[order[k - 1]]; val cur = raws[order[k]]
                    if (prev.amounts.size < 2 || cur.amounts.size < 2) continue
                    val delta = cur.amounts.last() - prev.amounts.last()
                    val amt = kotlin.math.abs(cur.amounts.first())
                    if (!cur.balanceOnly && kotlin.math.abs(kotlin.math.abs(delta) - amt) <= 1) { ok++; m[order[k]] = delta > 0 }
                }
                return ok to m
            }
            val idx = raws.indices.toList()
            val (okA, mA) = score(idx); val (okB, mB) = score(idx.reversed())
            val m = HashMap(if (okA >= okB) mA else mB)
            // Rows where only the balance was read: the amount is the change from the row before.
            val order = if (okA >= okB) idx else idx.reversed()
            for (k in 1 until order.size) {
                val cur = raws[order[k]]; val prev = raws[order[k - 1]]
                if (cur.balanceOnly || cur.amounts.size < 2 || cur.amounts.first() != 0L || prev.amounts.size < 2) continue
                val delta = cur.amounts.last() - prev.amounts.last()
                if (delta == 0L) continue
                raws[order[k]] = cur.copy(amounts = listOf(kotlin.math.abs(delta), cur.amounts.last())); m[order[k]] = delta > 0
            }
            raws.indices.map { m[it] }
        } else raws.map { null }

        val lines = raws.mapIndexedNotNull { i, r ->
            if (r.balanceOnly) return@mapIndexedNotNull null
            val amt = kotlin.math.abs(r.amounts.first())
            val income = signs[i] ?: when {
                r.amounts.first() < 0 -> false
                INCOME_HINT.containsMatchIn(r.desc) -> true
                else -> false
            }
            StatementLine(r.date, r.desc.ifEmpty { "תנועה" }, amt, income)
        }.filter { it.agorot > 0 }
        return if (lines.isEmpty()) null else StatementResult(lines, repIn, repOut, source)
    }
}
