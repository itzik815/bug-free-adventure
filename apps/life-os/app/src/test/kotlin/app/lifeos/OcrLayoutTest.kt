package app.lifeos

import app.lifeos.domain.OcrLayout
import app.lifeos.domain.OcrWord
import app.lifeos.domain.Statement
import app.lifeos.domain.StatementLine
import app.lifeos.domain.StatementResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth

/** Statements photographed / screenshotted from a bank app: red and green amounts in right-to-left rows. */
class OcrLayoutTest {
    /** Tesseract TSV (word level) → words, with a flag on the first word of each line. */
    private fun words(name: String): List<OcrWord> {
        var key = ""
        return javaClass.getResource("/statements/$name")!!.readText().lines().drop(1).mapNotNull { l ->
            val c = l.split('\t')
            if (c.size < 12 || c[0] != "5") return@mapNotNull null
            val k = "${c[2]}-${c[3]}-${c[4]}"; val start = k != key; key = k
            OcrWord(c[11], c[6].toInt(), c[7].toInt(), c[6].toInt() + c[8].toInt(), c[7].toInt() + c[9].toInt(), start)
        }
    }

    private fun page() = OcrLayout.merge(words("app-page-eng.tsv"), words("app-page-heb.tsv"))

    @Test fun mergesNumbersFromEnglishWithHebrewDescriptions() {
        val text = page()
        val lines = text.lines().filter { it.isNotBlank() }
        assertEquals(12, lines.size, text)
        // Movement first, running balance last; the date normalised.
        assertTrue(lines[0].startsWith("21.12.2026"), lines[0])
        assertTrue(lines[0].endsWith("-46.00 9,000.00"), lines[0])
        assertTrue(lines.any { it.contains("חיסכון") }, text)
    }

    @Test fun appStatementReadsEveryRow() {
        val r = Statement.fromText(page())!!
        assertEquals(12, r.lines.size)
        assertEquals(111000, r.income)          // 750 + 360
        assertEquals(309472, r.expenses)        // the eight debits
        assertEquals(150000, r.internalIn)      // savings withdrawal: not income
        assertEquals(30000, r.internalOut)      // savings deposit: not an expense
        val big = r.lines.first { it.agorot == 260576L }
        assertFalse(big.income); assertEquals(LocalDate.of(2026, 12, 13), big.date)
    }

    @Test fun overlappingScreenshotsCountRowsOnce() {
        val p = page().lines().filter { it.isNotBlank() }
        val shot1 = p.take(8).joinToString("\n"); val shot2 = p.drop(5).joinToString("\n")
        assertEquals(12, Statement.fromText("$shot1\n$shot2")!!.lines.size)
    }

    @Test fun lostAmountIsWorkedOutFromTheBalances() {
        // OCR kept only the balance of the middle row ("0.00" marks the missing amount).
        val text = """
            21.12.2026 קפה -46.00 9,000.00
            20.12.2026 הפקדה לחיסכון 0.00 9,046.00
            19.12.2026 מאפייה -8.00 9,346.00
            18.12.2026 גלידה -12.00 9,354.00
        """.trimIndent()
        val r = Statement.fromText(text)!!
        val dep = r.lines.first { it.description.contains("חיסכון") }
        assertEquals(30000, dep.agorot); assertFalse(dep.income); assertTrue(dep.internal)
    }

    @Test fun rowWithUnreadableDateTakesTheDateAbove() {
        val r = Statement.fromText("05.12.2026 קפה -10.00 500.00\nגלידה -20.00 510.00\n03.12.2026 לחם -5.00 530.00")!!
        assertEquals(3, r.lines.size)
        assertEquals(LocalDate.of(2026, 12, 5), r.lines[1].date)
    }

    @Test fun dateLikeAmountsAreNotMoney() {
        // "21.12" inside the date used to be read as ₪21.12.
        val r = Statement.fromText("21.12.2026 קפה -46.00 9,000.00\n20.12.2026 לחם -4.00 9,046.00")!!
        assertEquals(listOf(4600L, 400L), r.lines.map { it.agorot })
    }

    @Test fun internalTransfers() {
        assertTrue(Statement.isInternal("הפקדה לחיסכון"))
        assertTrue(Statement.isInternal("משיכה מחיסכון"))
        assertFalse(Statement.isInternal("נטו חסכון מרכז רימון")) // a supermarket
        assertFalse(Statement.isInternal("העברה לדני כהן"))
    }

    @Test fun severalMonthsAreSplit() {
        val r = StatementResult(listOf(
            StatementLine(LocalDate.of(2026, 10, 5), "משכורת", 500000, income = true),
            StatementLine(LocalDate.of(2026, 10, 9), "סופר", 120000, income = false),
            StatementLine(LocalDate.of(2026, 11, 2), "סופר", 80000, income = false),
            StatementLine(LocalDate.of(2026, 11, 3), "הפקדה לחיסכון", 100000, income = false),
        ))
        assertEquals(listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11)), r.months.map { it.month })
        assertEquals(380000, r.months[0].net)
        assertEquals(80000, r.months[1].expenses) // the savings deposit is left out
    }
}
