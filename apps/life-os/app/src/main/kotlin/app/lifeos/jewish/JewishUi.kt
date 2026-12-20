package app.lifeos.jewish

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.lifeos.data.AppSettings
import app.lifeos.data.PersonalDateEntity
import app.lifeos.data.PersonalDateKind
import app.lifeos.ui.LocalExtra
import java.time.Instant
import java.time.LocalDate

/** Jewish-calendar helpers shared by the screens, honouring the user's settings. */
object JewishUi {
    fun engine(s: AppSettings) = JewishCalendarEngine(s.inIsrael)

    fun visible(day: JewishDay, s: AppSettings): List<DayEvent> = day.events.filter {
        when (it.category) {
            HolidayCategory.NATIONAL, HolidayCategory.MEMORIAL -> s.showNational
            HolidayCategory.MINOR, HolidayCategory.SPECIAL_SHABBAT -> s.showMinor
            else -> true
        }
    }

    /** The Hebrew date to show for "now": after sunset it is already tomorrow's (if enabled). */
    fun hebrewToday(s: AppSettings, now: Instant = Instant.now()): HebrewDate =
        if (s.hebrewDateAfterSunset) HebrewNow.at(now, s.place, s.zmanim)
        else HebrewDate.of(now.atZone(s.place.zone).toLocalDate())

    /** Occurrences of personal Hebrew dates between [from] and [to] (inclusive), by daytime date. */
    fun personalIn(list: List<PersonalDateEntity>, from: LocalDate, to: LocalDate, s: AppSettings): Map<LocalDate, List<Pair<PersonalDateEntity, Int>>> {
        val years = (HebrewDate.of(from).year..HebrewDate.of(to).year)
        val out = HashMap<LocalDate, MutableList<Pair<PersonalDateEntity, Int>>>()
        for (p in list) {
            val original = HebrewDate(p.hebrewYear, p.hebrewMonth, p.hebrewDay)
            for (y in years) {
                val d = Anniversaries.occurrence(kindOf(p.kind), original, y, s.adarYahrzeitInAdar2) ?: continue
                if (!d.isBefore(from) && !d.isAfter(to)) out.getOrPut(d) { mutableListOf() } += p to Anniversaries.count(original, y)
            }
        }
        return out
    }

    fun kindOf(k: PersonalDateKind) = when (k) {
        PersonalDateKind.BIRTHDAY -> AnniversaryKind.BIRTHDAY
        PersonalDateKind.WEDDING -> AnniversaryKind.WEDDING
        PersonalDateKind.YAHRZEIT -> AnniversaryKind.YAHRZEIT
    }

    fun personalLabel(p: PersonalDateEntity, n: Int): String = when (p.kind) {
        PersonalDateKind.BIRTHDAY -> "יום הולדת עברי: ${p.name} ($n)"
        PersonalDateKind.WEDDING -> "יום נישואין עברי: ${p.name} ($n)"
        PersonalDateKind.YAHRZEIT -> "יארצייט: ${p.name}"
    }

    @Composable
    fun color(c: HolidayCategory): Color {
        val x = LocalExtra.current
        return when (c) {
            HolidayCategory.YOM_TOV, HolidayCategory.CHOL_HAMOED, HolidayCategory.EREV, HolidayCategory.CHANUKAH,
            HolidayCategory.PURIM -> x.holiday
            HolidayCategory.FAST -> x.fast
            HolidayCategory.NATIONAL -> x.national
            HolidayCategory.MEMORIAL -> x.muted
            HolidayCategory.ROSH_CHODESH, HolidayCategory.MINOR, HolidayCategory.SPECIAL_SHABBAT -> x.gold
        }
    }

    /** Next and previous Hebrew month, handling Adar I/II and the Tishrei year change. */
    fun nextMonth(year: Int, month: Int): Pair<Int, Int> = when {
        month == HebrewDate.ELUL -> (year + 1) to HebrewDate.TISHREI
        month == HebrewDate.lastMonthOfYear(year) -> year to HebrewDate.NISAN
        else -> year to month + 1
    }

    fun prevMonth(year: Int, month: Int): Pair<Int, Int> = when (month) {
        HebrewDate.TISHREI -> (year - 1) to HebrewDate.ELUL
        HebrewDate.NISAN -> year to HebrewDate.lastMonthOfYear(year)
        else -> year to month - 1
    }
}
