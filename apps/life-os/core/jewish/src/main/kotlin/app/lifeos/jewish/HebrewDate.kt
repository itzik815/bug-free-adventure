package app.lifeos.jewish

import com.kosherjava.zmanim.hebrewcalendar.HebrewDateFormatter
import com.kosherjava.zmanim.hebrewcalendar.JewishDate
import java.time.LocalDate

/**
 * A Hebrew calendar date. Months use KosherJava numbering: Nisan = 1 … Adar = 12, Adar II = 13.
 * In a leap year month 12 is Adar I.
 */
data class HebrewDate(val year: Int, val month: Int, val day: Int) : Comparable<HebrewDate> {

    fun toLocalDate(): LocalDate = JewishDate(year, month, day).localDate

    val isLeapYear: Boolean get() = JewishDate.isJewishLeapYear(year)

    override fun compareTo(other: HebrewDate): Int = toLocalDate().compareTo(other.toLocalDate())

    companion object {
        const val NISAN = JewishDate.NISSAN
        const val IYAR = JewishDate.IYAR
        const val SIVAN = JewishDate.SIVAN
        const val TAMMUZ = JewishDate.TAMMUZ
        const val AV = JewishDate.AV
        const val ELUL = JewishDate.ELUL
        const val TISHREI = JewishDate.TISHREI
        const val CHESHVAN = JewishDate.CHESHVAN
        const val KISLEV = JewishDate.KISLEV
        const val TEVET = JewishDate.TEVES
        const val SHEVAT = JewishDate.SHEVAT
        const val ADAR = JewishDate.ADAR
        const val ADAR_II = JewishDate.ADAR_II

        /** The Hebrew date whose daytime falls on [date] (i.e. before that day's sunset). */
        fun of(date: LocalDate): HebrewDate {
            val jd = JewishDate(date)
            return HebrewDate(jd.jewishYear, jd.jewishMonth, jd.jewishDayOfMonth)
        }

        fun isLeapYear(year: Int) = JewishDate.isJewishLeapYear(year)

        fun lastMonthOfYear(year: Int) = if (isLeapYear(year)) ADAR_II else ADAR

        fun daysInMonth(year: Int, month: Int): Int = JewishDate(year, month, 1).daysInJewishMonth

        fun isCheshvanLong(year: Int): Boolean = JewishDate(year, TISHREI, 1).isCheshvanLong

        fun isKislevShort(year: Int): Boolean = JewishDate(year, TISHREI, 1).isKislevShort

        /** Gregorian date of [day] in [month] of [year], letting days past the month's end roll into the next month. */
        fun gregorianWithOverflow(year: Int, month: Int, day: Int): LocalDate =
            HebrewDate(year, month, 1).toLocalDate().plusDays((day - 1).toLong())

        /** Months in calendar order for a Hebrew year (Tishrei first). */
        fun monthsInYear(year: Int): List<Int> =
            (TISHREI..lastMonthOfYear(year)).toList() + (NISAN..ELUL).toList()
    }
}

/** Hebrew-language formatting: "י״ד באדר ב׳ תשפ״ד". */
object HebrewFormat {
    private val numbers = HebrewDateFormatter().apply {
        isHebrewFormat = true
        isUseGershGershayim = true
        isUseLongHebrewYears = false
    }
    private val plainNumbers = HebrewDateFormatter().apply {
        isHebrewFormat = true
        isUseGershGershayim = false
        isUseLongHebrewYears = false
    }

    fun monthName(year: Int, month: Int): String = when (month) {
        HebrewDate.NISAN -> "ניסן"
        HebrewDate.IYAR -> "אייר"
        HebrewDate.SIVAN -> "סיוון"
        HebrewDate.TAMMUZ -> "תמוז"
        HebrewDate.AV -> "אב"
        HebrewDate.ELUL -> "אלול"
        HebrewDate.TISHREI -> "תשרי"
        HebrewDate.CHESHVAN -> "חשוון"
        HebrewDate.KISLEV -> "כסלו"
        HebrewDate.TEVET -> "טבת"
        HebrewDate.SHEVAT -> "שבט"
        HebrewDate.ADAR -> if (HebrewDate.isLeapYear(year)) "אדר א׳" else "אדר"
        HebrewDate.ADAR_II -> "אדר ב׳"
        else -> throw IllegalArgumentException("month $month")
    }

    /** "י״ד", "ט״ו", "כ׳". */
    fun number(n: Int): String = numbers.formatHebrewNumber(n)

    /** Compact form for calendar cells: "יד", "טו", "כ". */
    fun numberPlain(n: Int): String = plainNumbers.formatHebrewNumber(n)

    /** "תשפ״ו" */
    fun year(year: Int): String = numbers.formatHebrewNumber(year % 1000)

    /** "י״ד באדר ב׳ תשפ״ד" */
    fun full(d: HebrewDate): String = "${number(d.day)} ב${monthName(d.year, d.month)} ${year(d.year)}"

    /** "י״ד באדר ב׳" */
    fun dayMonth(d: HebrewDate): String = "${number(d.day)} ב${monthName(d.year, d.month)}"

    /** "אדר ב׳ תשפ״ד" */
    fun monthYear(year: Int, month: Int): String = "${monthName(year, month)} ${year(year)}"
}
