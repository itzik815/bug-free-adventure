package app.lifeos.ui

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Gregorian dates and times in Hebrew. */
object Fmt {
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    val MONTHS = listOf("ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר")

    fun dayName(d: DayOfWeek): String = when (d) {
        DayOfWeek.SUNDAY -> "ראשון"; DayOfWeek.MONDAY -> "שני"; DayOfWeek.TUESDAY -> "שלישי"
        DayOfWeek.WEDNESDAY -> "רביעי"; DayOfWeek.THURSDAY -> "חמישי"; DayOfWeek.FRIDAY -> "שישי"; DayOfWeek.SATURDAY -> "שבת"
    }

    /** One-letter weekday headers: א ב ג ד ה ו ש */
    fun dayLetter(d: DayOfWeek): String = when (d) {
        DayOfWeek.SUNDAY -> "א׳"; DayOfWeek.MONDAY -> "ב׳"; DayOfWeek.TUESDAY -> "ג׳"
        DayOfWeek.WEDNESDAY -> "ד׳"; DayOfWeek.THURSDAY -> "ה׳"; DayOfWeek.FRIDAY -> "ו׳"; DayOfWeek.SATURDAY -> "ש׳"
    }

    /** "יום שלישי, 14 במרץ 2026" */
    fun long(d: LocalDate, withYear: Boolean = true): String =
        "יום ${dayName(d.dayOfWeek)}, ${d.dayOfMonth} ב${MONTHS[d.monthValue - 1]}" + if (withYear) " ${d.year}" else ""

    /** "14 במרץ" */
    fun dayMonth(d: LocalDate): String = "${d.dayOfMonth} ב${MONTHS[d.monthValue - 1]}"

    /** "14.3.2026" */
    fun short(d: LocalDate): String = "${d.dayOfMonth}.${d.monthValue}.${d.year}"

    fun month(m: YearMonth): String = "${MONTHS[m.monthValue - 1]} ${m.year}"

    fun time(t: LocalTime): String = t.format(hhmm)

    fun time(ms: Long, zone: ZoneId): String = Instant.ofEpochMilli(ms).atZone(zone).format(hhmm)

    fun time(i: Instant, zone: ZoneId): String = i.atZone(zone).format(hhmm)

    fun relative(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
        today -> "היום"
        today.plusDays(1) -> "מחר"
        today.minusDays(1) -> "אתמול"
        else -> if (d.isAfter(today) && d.isBefore(today.plusDays(7))) "יום ${dayName(d.dayOfWeek)}" else short(d)
    }

    fun minutesOfDay(m: Int): String = "%02d:%02d".format(m / 60, m % 60)
}

/** Isolates a left-to-right run (numbers, ₪, times, Latin) inside Hebrew text. */
fun ltr(s: String) = "\u2066$s\u2069"
