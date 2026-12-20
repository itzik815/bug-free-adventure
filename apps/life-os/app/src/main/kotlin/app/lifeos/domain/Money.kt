package app.lifeos.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

/** Money in agorot. */
object Money {
    private val symbols = DecimalFormatSymbols(Locale.US)
    private val whole = DecimalFormat("#,##0", symbols)
    private val cents = DecimalFormat("#,##0.00", symbols)

    /** "₪1,234" / "₪1,234.50" / "-₪80" */
    fun format(agorot: Long): String {
        val sign = if (agorot < 0) "-" else ""
        val a = abs(agorot)
        val body = if (a % 100 == 0L) whole.format(a / 100) else cents.format(a / 100.0)
        return "$sign₪$body"
    }

    /** Parses "1,234.5", "₪80", "80.05" → agorot; null if not a positive amount. */
    fun parse(text: String): Long? {
        val clean = text.replace("₪", "").replace(",", "").replace(" ", "").trim()
        if (clean.isEmpty()) return null
        val v = clean.toBigDecimalOrNull() ?: return null
        if (v.signum() <= 0) return null
        return v.setScale(2, RoundingMode.HALF_UP).multiply(BigDecimal(100)).toLong()
    }

    /** For editing: 12345 → "123.45", 12300 → "123". */
    fun toInput(agorot: Long): String = if (agorot % 100 == 0L) (agorot / 100).toString() else "%.2f".format(Locale.US, agorot / 100.0)
}
