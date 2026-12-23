package app.lifeos

import app.lifeos.domain.Statement
import app.lifeos.domain.Xlsx
import app.lifeos.integrations.StatementReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StatementTest {
    private fun res(name: String) = javaClass.getResource("/statements/$name")!!.readText()

    @Test fun amountsAndDates() {
        assertEquals(123450L, Statement.amount("1,234.50"))
        assertEquals(-4500L, Statement.amount("-45"))
        assertEquals(-4500L, Statement.amount("45.00-"))
        assertEquals(-4500L, Statement.amount("(45.00)"))
        assertEquals(4500L, Statement.amount("₪ 45"))
        assertEquals(12590L, Statement.amount("125.90000000000001"))
        assertNull(Statement.amount("שופרסל"))
        assertEquals(LocalDate.of(2026, 11, 3), Statement.date("03/11/2026"))
        assertEquals(LocalDate.of(2026, 11, 3), Statement.date("3.11.26"))
        assertEquals(LocalDate.of(2026, 11, 3), Statement.date("2026-11-03"))
        assertEquals(LocalDate.of(2026, 11, 3), Statement.date("46329")) // Excel serial
    }

    /** Bank export with debit/credit columns (Hapoalim / Leumi style), Hebrew CSV in windows-1255. */
    @Test fun bankCsv() {
        val csv = """
            בנק לדוגמה,,,,
            תאריך,תיאור הפעולה,אסמכתא,חובה,זכות,יתרה בש"ח
            02/11/2026,שופרסל דיל,1234,325.40,,"4,674.60"
            03/11/2026,משכורת,99,,"12,500.00","17,174.60"
            05/11/2026,הוראת קבע חברת החשמל,77,412.00,,"16,762.60"
            ,סה"כ,,737.40,"12,500.00",
        """.trimIndent()
        val text = StatementReader.text(csv.toByteArray(charset("windows-1255")))
        val r = Statement.fromTable(Statement.csv(text))!!
        assertEquals(3, r.lines.size)
        assertEquals(1250000L, r.income); assertEquals(73740L, r.expenses)
        assertEquals("מזון", r.lines[0].category)
        assertEquals("משכורת", r.lines[1].category)
        assertEquals(73740L, r.reportedExpenses); assertEquals(1250000L, r.reportedIncome)
        assertEquals(YearMonth.of(2026, 11), r.month)
        // Salary and the electricity standing order will repeat next month.
        assertEquals(1250000L, r.expectedIncome); assertEquals(41200L, r.expectedExpenses)
    }

    /** Credit-card export (Max / Isracard style) as .xlsx: one amount column, refunds negative. */
    @Test fun cardXlsx() {
        val shared = listOf("תאריך עסקה", "שם בית העסק", "סכום עסקה", "סכום חיוב", "רמי לוי", "זיכוי קסטרו", "פז")
        val sheet = """<worksheet><sheetData>
            <row r="1"><c r="A1" t="inlineStr"><is><t>פירוט עסקאות</t></is></c></row>
            <row r="2"><c r="A2" t="s"><v>0</v></c><c r="B2" t="s"><v>1</v></c><c r="C2" t="s"><v>2</v></c><c r="D2" t="s"><v>3</v></c></row>
            <row r="3"><c r="A3"><v>46329</v></c><c r="B3" t="s"><v>4</v></c><c r="C3"><v>412.3</v></c><c r="D3"><v>412.3</v></c></row>
            <row r="4"><c r="A4"><v>46340</v></c><c r="B4" t="s"><v>5</v></c><c r="C4"><v>-120</v></c><c r="D4"><v>-120</v></c></row>
            <row r="5"><c r="A5"><v>46345</v></c><c r="B5" t="s"><v>6</v></c><c r="D5"><v>300.00000000000006</v></c></row>
        </sheetData></worksheet>"""
        val sst = "<sst>" + shared.joinToString("") { "<si><t>$it</t></si>" } + "</sst>"
        val bytes = ByteArrayOutputStream().also { b ->
            ZipOutputStream(b).use { z ->
                z.putNextEntry(ZipEntry("xl/sharedStrings.xml")); z.write(sst.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml")); z.write(sheet.toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertTrue(Xlsx.isXlsx(bytes))
        val r = Statement.fromTable(Xlsx.rows(bytes))!!
        assertEquals(3, r.lines.size)
        assertEquals(71230L, r.expenses)   // 412.30 + 300 — "סכום חיוב" is the column used
        assertEquals(12000L, r.income)     // the refund
        assertEquals(LocalDate.of(2026, 11, 3), r.lines[0].date)
        assertEquals("תחבורה", r.lines[2].category)
    }

    @Test fun htmlDisguisedAsXls() {
        val html = "<html><table><tr><th>תאריך</th><th>תיאור</th><th>סכום</th></tr>" +
            "<tr><td>01/11/2026</td><td>העברה מאבא</td><td>1,000.00</td></tr>" +
            "<tr><td>02/11/2026</td><td>סופר&nbsp;פארם</td><td>-89.90</td></tr></table></html>"
        val r = Statement.fromTable(Statement.htmlTable(html))!!
        assertEquals(100000L, r.income); assertEquals(8990L, r.expenses)
        assertEquals("סופר פארם", r.lines[1].description)
        assertEquals("בריאות", r.lines[1].category)
    }

    /** Real Tesseract output (the app's own Hebrew + English models) of a rendered bank statement. */
    @Test fun bankOcr() {
        for (f in listOf("bank-ocr.txt", "bank-photo-ocr.txt")) {
            val r = Statement.fromText(res(f))!!
            assertEquals(8, r.lines.size, f)                 // the opening balance is not a movement
            assertEquals(1350000L, r.income, f)              // salary + transfer, told apart by the balance column
            assertEquals(539630L, r.expenses, f)
            assertEquals(539630L, r.reportedExpenses, f)
            assertEquals(1350000L, r.reportedIncome, f)
            assertTrue(r.lines.first { it.agorot == 1250000L }.income)
            assertFalse(r.lines.first { it.agorot == 420000L }.income)
        }
    }

    /** OCR of a card statement where one date was misread: the shortfall must be visible against the printed total. */
    @Test fun cardOcrRecoversLineWithLostDate() {
        val r = Statement.fromText(res("card-ocr.txt"))!!
        assertEquals(85120L, r.reportedExpenses)
        assertEquals(97120L, r.expenses)                   // 412.30 + 156 + 48 + 300 (date lost, taken from the row above) + 54.90
        assertEquals(12000L, r.income)                     // "זיכוי"
        assertTrue(r.matchesReported())                    // the card's total is after the refund
        assertTrue(!r.copy(lines = r.lines.drop(1)).matchesReported())
    }

    @Test fun notAStatement() {
        assertNull(Statement.fromText("שלום, מה שלומך? נתראה מחר"))
        assertNull(Statement.fromTable(listOf(listOf("שם", "טלפון"), listOf("דני", "050-1234567"))))
        assertTrue(Xlsx.isLegacyXls(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 0, 0, 0, 0)))
    }
}
