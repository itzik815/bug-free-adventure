package app.lifeos.jewish

import com.kosherjava.zmanim.hebrewcalendar.HebrewDateFormatter
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar.Parshah
import java.time.DayOfWeek
import java.time.LocalDate

enum class HolidayCategory {
    /** Yom Tov: work is forbidden, candle lighting and Kiddush. */
    YOM_TOV,
    CHOL_HAMOED,
    EREV,
    FAST,
    ROSH_CHODESH,
    CHANUKAH,
    PURIM,
    MINOR,
    /** Israeli national days (Independence Day, Herzl Day, ...). */
    NATIONAL,
    /** Israeli memorial days. */
    MEMORIAL,
    SPECIAL_SHABBAT,
}

enum class HolidayKey(val category: HolidayCategory) {
    EREV_PESACH(HolidayCategory.EREV),
    PESACH_1(HolidayCategory.YOM_TOV),
    PESACH_2(HolidayCategory.YOM_TOV),
    CHOL_HAMOED_PESACH(HolidayCategory.CHOL_HAMOED),
    PESACH_7(HolidayCategory.YOM_TOV),
    PESACH_8(HolidayCategory.YOM_TOV),
    PESACH_SHENI(HolidayCategory.MINOR),
    LAG_BAOMER(HolidayCategory.MINOR),
    EREV_SHAVUOT(HolidayCategory.EREV),
    SHAVUOT_1(HolidayCategory.YOM_TOV),
    SHAVUOT_2(HolidayCategory.YOM_TOV),
    FAST_17_TAMMUZ(HolidayCategory.FAST),
    EREV_TISHA_BAV(HolidayCategory.EREV),
    TISHA_BAV(HolidayCategory.FAST),
    TU_BAV(HolidayCategory.MINOR),
    EREV_ROSH_HASHANA(HolidayCategory.EREV),
    ROSH_HASHANA_1(HolidayCategory.YOM_TOV),
    ROSH_HASHANA_2(HolidayCategory.YOM_TOV),
    FAST_GEDALIAH(HolidayCategory.FAST),
    EREV_YOM_KIPPUR(HolidayCategory.EREV),
    YOM_KIPPUR(HolidayCategory.YOM_TOV),
    EREV_SUKKOT(HolidayCategory.EREV),
    SUKKOT_1(HolidayCategory.YOM_TOV),
    SUKKOT_2(HolidayCategory.YOM_TOV),
    CHOL_HAMOED_SUKKOT(HolidayCategory.CHOL_HAMOED),
    HOSHANA_RABBA(HolidayCategory.CHOL_HAMOED),
    SHMINI_ATZERET(HolidayCategory.YOM_TOV),
    SIMCHAT_TORAH(HolidayCategory.YOM_TOV),
    /** Day N (1..8) of Chanukah. */
    CHANUKAH(HolidayCategory.CHANUKAH),
    /** Tonight N candles are lit. */
    CHANUKAH_CANDLES(HolidayCategory.CHANUKAH),
    FAST_10_TEVET(HolidayCategory.FAST),
    TU_BISHVAT(HolidayCategory.MINOR),
    PURIM_KATAN(HolidayCategory.MINOR),
    SHUSHAN_PURIM_KATAN(HolidayCategory.MINOR),
    FAST_ESTHER(HolidayCategory.FAST),
    EREV_PURIM(HolidayCategory.PURIM),
    PURIM(HolidayCategory.PURIM),
    SHUSHAN_PURIM(HolidayCategory.PURIM),
    TAANIT_BECHOROT(HolidayCategory.FAST),
    ROSH_CHODESH(HolidayCategory.ROSH_CHODESH),
    YOM_HASHOAH(HolidayCategory.MEMORIAL),
    YOM_HAZIKARON(HolidayCategory.MEMORIAL),
    YOM_HAATZMAUT(HolidayCategory.NATIONAL),
    YOM_YERUSHALAYIM(HolidayCategory.NATIONAL),
    YOM_HAALIYAH(HolidayCategory.NATIONAL),
    HERZL_DAY(HolidayCategory.NATIONAL),
    JABOTINSKY_DAY(HolidayCategory.NATIONAL),
    BEN_GURION_DAY(HolidayCategory.NATIONAL),
    RABIN_MEMORIAL_DAY(HolidayCategory.MEMORIAL),
    SIGD(HolidayCategory.NATIONAL),
    HEBREW_LANGUAGE_DAY(HolidayCategory.NATIONAL),
    FAMILY_DAY(HolidayCategory.NATIONAL),
    SWORDS_OF_IRON_MEMORIAL_DAY(HolidayCategory.MEMORIAL),
    SHABBAT_SHEKALIM(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_ZACHOR(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_PARAH(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_HACHODESH(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_HAGADOL(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_SHUVA(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_SHIRA(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_CHAZON(HolidayCategory.SPECIAL_SHABBAT),
    SHABBAT_NACHAMU(HolidayCategory.SPECIAL_SHABBAT),
}

/** One thing that happens on a day. [number] is the Chanukah day / candle count where relevant. */
data class DayEvent(val key: HolidayKey, val title: String, val number: Int = 0) {
    val category: HolidayCategory get() = key.category
}

data class JewishDay(
    val date: LocalDate,
    /** The Hebrew date of the daytime of [date]. After sunset the Hebrew date is the next one. */
    val hebrew: HebrewDate,
    val events: List<DayEvent>,
    /** Weekly Torah portion read this Shabbat (null on weekdays and on Shabbatot with a holiday reading). */
    val parsha: String?,
    /** Day of the Omer counted for this day (1..49), or null. */
    val omer: Int?,
    val isShabbat: Boolean,
    /** Shabbat or Yom Tov: melacha is forbidden. */
    val isRestDay: Boolean,
    /** Tonight begins Shabbat or Yom Tov. */
    val restDayTonight: Boolean,
    /** Tonight Shabbat/Yom Tov ends with Havdalah. */
    val havdalahTonight: Boolean,
    val isFast: Boolean,
) {
    val hasHoliday: Boolean get() = events.any { it.category != HolidayCategory.SPECIAL_SHABBAT }
}

/** Builds [JewishDay]s for Israel or the diaspora. Pure and offline. */
class JewishCalendarEngine(val inIsrael: Boolean) {

    fun day(date: LocalDate): JewishDay {
        val jc = cal(date)
        val tomorrow = cal(date.plusDays(1))
        val h = HebrewDate(jc.jewishYear, jc.jewishMonth, jc.jewishDayOfMonth)
        val isShabbat = date.dayOfWeek == DayOfWeek.SATURDAY
        val events = buildList {
            addAll(holidayEvents(jc, h, date))
            addAll(modernEvents(h, date))
            if (isShabbat) specialShabbat(jc)?.let { add(it) }
        }
        val parsha = if (isShabbat) jc.parshah.takeIf { it != Parshah.NONE }?.let { parshaName(it) } else null
        val restToday = jc.isAssurBemelacha
        val restTomorrow = tomorrow.isAssurBemelacha
        return JewishDay(
            date = date,
            hebrew = h,
            events = events,
            parsha = parsha,
            omer = jc.dayOfOmer.takeIf { it > 0 },
            isShabbat = isShabbat,
            isRestDay = restToday,
            restDayTonight = restTomorrow,
            havdalahTonight = restToday && !restTomorrow,
            isFast = jc.isTaanis || jc.isTaanisBechoros,
        )
    }

    fun range(from: LocalDate, toInclusive: LocalDate): List<JewishDay> =
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(toInclusive) }.map { day(it) }.toList()

    private fun cal(date: LocalDate) = JewishCalendar(date).apply {
        inIsrael = this@JewishCalendarEngine.inIsrael
        isUseModernHolidays = true
    }

    private fun holidayEvents(jc: JewishCalendar, h: HebrewDate, date: LocalDate): List<DayEvent> {
        val out = ArrayList<DayEvent>(3)
        val d = h.day
        when (jc.yomTovIndex) {
            JewishCalendar.EREV_PESACH -> out += ev(HolidayKey.EREV_PESACH, "ערב פסח")
            JewishCalendar.PESACH -> out += when (d) {
                15 -> ev(HolidayKey.PESACH_1, "פסח")
                16 -> ev(HolidayKey.PESACH_2, "פסח – יום טוב שני")
                21 -> ev(HolidayKey.PESACH_7, "שביעי של פסח")
                else -> ev(HolidayKey.PESACH_8, "אחרון של פסח")
            }
            JewishCalendar.CHOL_HAMOED_PESACH -> out += ev(HolidayKey.CHOL_HAMOED_PESACH, "חול המועד פסח")
            JewishCalendar.PESACH_SHENI -> out += ev(HolidayKey.PESACH_SHENI, "פסח שני")
            JewishCalendar.LAG_BAOMER -> out += ev(HolidayKey.LAG_BAOMER, "ל״ג בעומר")
            JewishCalendar.EREV_SHAVUOS -> out += ev(HolidayKey.EREV_SHAVUOT, "ערב שבועות")
            JewishCalendar.SHAVUOS -> out += if (d == 6) ev(HolidayKey.SHAVUOT_1, "שבועות")
            else ev(HolidayKey.SHAVUOT_2, "שבועות – יום טוב שני")
            JewishCalendar.SEVENTEEN_OF_TAMMUZ ->
                out += ev(HolidayKey.FAST_17_TAMMUZ, if (d == 18) "צום י״ז בתמוז (נדחה)" else "צום י״ז בתמוז")
            JewishCalendar.TISHA_BEAV -> out += ev(HolidayKey.TISHA_BAV, if (d == 10) "תשעה באב (נדחה)" else "תשעה באב")
            JewishCalendar.TU_BEAV -> out += ev(HolidayKey.TU_BAV, "ט״ו באב")
            JewishCalendar.EREV_ROSH_HASHANA -> out += ev(HolidayKey.EREV_ROSH_HASHANA, "ערב ראש השנה")
            JewishCalendar.ROSH_HASHANA -> out += if (d == 1) ev(HolidayKey.ROSH_HASHANA_1, "ראש השנה ${HebrewFormat.year(h.year)}")
            else ev(HolidayKey.ROSH_HASHANA_2, "ראש השנה – יום שני")
            JewishCalendar.FAST_OF_GEDALYAH -> out += ev(HolidayKey.FAST_GEDALIAH, if (d == 4) "צום גדליה (נדחה)" else "צום גדליה")
            JewishCalendar.EREV_YOM_KIPPUR -> out += ev(HolidayKey.EREV_YOM_KIPPUR, "ערב יום כיפור")
            JewishCalendar.YOM_KIPPUR -> out += ev(HolidayKey.YOM_KIPPUR, "יום כיפור")
            JewishCalendar.EREV_SUCCOS -> out += ev(HolidayKey.EREV_SUKKOT, "ערב סוכות")
            JewishCalendar.SUCCOS -> out += if (d == 15) ev(HolidayKey.SUKKOT_1, "סוכות")
            else ev(HolidayKey.SUKKOT_2, "סוכות – יום טוב שני")
            JewishCalendar.CHOL_HAMOED_SUCCOS -> out += ev(HolidayKey.CHOL_HAMOED_SUKKOT, "חול המועד סוכות")
            JewishCalendar.HOSHANA_RABBA -> out += ev(HolidayKey.HOSHANA_RABBA, "הושענא רבה")
            JewishCalendar.SHEMINI_ATZERES -> out += ev(
                HolidayKey.SHMINI_ATZERET,
                if (inIsrael) "שמיני עצרת ושמחת תורה" else "שמיני עצרת",
            )
            JewishCalendar.SIMCHAS_TORAH -> out += ev(HolidayKey.SIMCHAT_TORAH, "שמחת תורה")
            JewishCalendar.TENTH_OF_TEVES -> out += ev(HolidayKey.FAST_10_TEVET, "צום עשרה בטבת")
            JewishCalendar.TU_BESHVAT -> out += ev(HolidayKey.TU_BISHVAT, "ט״ו בשבט")
            JewishCalendar.PURIM_KATAN -> out += ev(HolidayKey.PURIM_KATAN, "פורים קטן")
            JewishCalendar.SHUSHAN_PURIM_KATAN -> out += ev(HolidayKey.SHUSHAN_PURIM_KATAN, "שושן פורים קטן")
            JewishCalendar.FAST_OF_ESTHER -> out += ev(HolidayKey.FAST_ESTHER, if (d == 13) "תענית אסתר" else "תענית אסתר (מוקדמת)")
            JewishCalendar.PURIM -> out += ev(HolidayKey.PURIM, "פורים")
            JewishCalendar.SHUSHAN_PURIM -> out += ev(HolidayKey.SHUSHAN_PURIM, "שושן פורים")
            // Rosh Chodesh, Chanukah, Yom HaShoah etc. are handled below / in modernEvents
        }
        // Erev Purim (Megillah reading at night) is 13 Adar even when the fast was moved earlier.
        val purimMonth = if (h.isLeapYear) HebrewDate.ADAR_II else HebrewDate.ADAR
        if (h.month == purimMonth && d == 13) out += ev(HolidayKey.EREV_PURIM, "ערב פורים")
        // Erev Tisha B'Av: the day before the (possibly postponed) fast.
        if (cal(date.plusDays(1)).yomTovIndex == JewishCalendar.TISHA_BEAV) out += ev(HolidayKey.EREV_TISHA_BAV, "ערב תשעה באב")
        if (jc.isTaanisBechoros) out += ev(HolidayKey.TAANIT_BECHOROT, "תענית בכורות")
        if (jc.isRoshChodesh) {
            // Day 30 belongs to the next month's Rosh Chodesh.
            val (yy, mm) = if (d == 30) nextMonth(h.year, h.month) else h.year to h.month
            out += ev(HolidayKey.ROSH_CHODESH, "ראש חודש ${HebrewFormat.monthName(yy, mm)}")
        }
        val chanukahDay = jc.dayOfChanukah
        if (chanukahDay > 0) out += DayEvent(HolidayKey.CHANUKAH, "חנוכה – יום ${ORDINAL_F[chanukahDay - 1]}", chanukahDay)
        val tonight = cal(date.plusDays(1)).dayOfChanukah
        if (tonight > 0) out += DayEvent(HolidayKey.CHANUKAH_CANDLES, "הערב מדליקים נר ${ORDINAL_M[tonight - 1]} של חנוכה", tonight)
        if (jc.yomTovIndex == JewishCalendar.YOM_HASHOAH) out += ev(HolidayKey.YOM_HASHOAH, "יום הזיכרון לשואה ולגבורה")
        if (jc.yomTovIndex == JewishCalendar.YOM_HAZIKARON) out += ev(HolidayKey.YOM_HAZIKARON, "יום הזיכרון לחללי מערכות ישראל ולנפגעי פעולות האיבה")
        if (jc.yomTovIndex == JewishCalendar.YOM_HAATZMAUT) out += ev(HolidayKey.YOM_HAATZMAUT, "יום העצמאות")
        if (jc.yomTovIndex == JewishCalendar.YOM_YERUSHALAYIM) out += ev(HolidayKey.YOM_YERUSHALAYIM, "יום ירושלים")
        return out
    }

    private fun modernEvents(h: HebrewDate, date: LocalDate): List<DayEvent> =
        ModernDays.ALL.filter { it.observed(h.year) == date }.map { ev(it.key, it.title) }

    private fun specialShabbat(jc: JewishCalendar): DayEvent? = when (jc.specialShabbos) {
        Parshah.SHKALIM -> ev(HolidayKey.SHABBAT_SHEKALIM, "שבת שקלים")
        Parshah.ZACHOR -> ev(HolidayKey.SHABBAT_ZACHOR, "שבת זכור")
        Parshah.PARA -> ev(HolidayKey.SHABBAT_PARAH, "שבת פרה")
        Parshah.HACHODESH -> ev(HolidayKey.SHABBAT_HACHODESH, "שבת החודש")
        Parshah.HAGADOL -> ev(HolidayKey.SHABBAT_HAGADOL, "שבת הגדול")
        Parshah.SHUVA -> ev(HolidayKey.SHABBAT_SHUVA, "שבת שובה")
        Parshah.SHIRA -> ev(HolidayKey.SHABBAT_SHIRA, "שבת שירה")
        Parshah.CHAZON -> ev(HolidayKey.SHABBAT_CHAZON, "שבת חזון")
        Parshah.NACHAMU -> ev(HolidayKey.SHABBAT_NACHAMU, "שבת נחמו")
        else -> null
    }

    private fun ev(key: HolidayKey, title: String) = DayEvent(key, title)

    companion object {
        private val ORDINAL_F = listOf("ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שביעי", "שמיני")
        private val ORDINAL_M = ORDINAL_F
        private val formatter = HebrewDateFormatter().apply { isHebrewFormat = true }

        /** "בראשית", "ויקהל פקודי" */
        fun parshaName(p: Parshah): String = formatter.formatParshah(p).trim()

        private fun nextMonth(year: Int, month: Int): Pair<Int, Int> = when {
            month == HebrewDate.ELUL -> (year + 1) to HebrewDate.TISHREI
            month == HebrewDate.lastMonthOfYear(year) -> year to HebrewDate.NISAN
            else -> year to month + 1
        }
    }
}

/**
 * Israeli national and memorial days not provided by KosherJava, with the postponement rules
 * used in Israel (verified against Hebcal for 2024–2035 in the tests).
 */
internal class ModernDay(
    val key: HolidayKey,
    val title: String,
    private val month: Int,
    private val day: Int,
    private val firstYear: Int = 0,
    private val shift: (DayOfWeek) -> Long = { 0 },
) {
    private val cache = HashMap<Int, LocalDate?>()

    fun observed(hebrewYear: Int): LocalDate? = synchronized(cache) {
        cache.getOrPut(hebrewYear) {
            if (hebrewYear < firstYear) null
            else HebrewDate(hebrewYear, month, day).toLocalDate().let { it.plusDays(shift(it.dayOfWeek)) }
        }
    }
}

internal object ModernDays {
    private val satToSun: (DayOfWeek) -> Long = { if (it == DayOfWeek.SATURDAY) 1 else 0 }
    private val friSatToThu: (DayOfWeek) -> Long = {
        when (it) { DayOfWeek.FRIDAY -> -1; DayOfWeek.SATURDAY -> -2; else -> 0 }
    }
    private val friSatToSun: (DayOfWeek) -> Long = {
        when (it) { DayOfWeek.FRIDAY -> 2; DayOfWeek.SATURDAY -> 1; else -> 0 }
    }

    val ALL = listOf(
        ModernDay(HolidayKey.YOM_HAALIYAH, "יום העלייה", HebrewDate.NISAN, 10),
        ModernDay(HolidayKey.HERZL_DAY, "יום הרצל", HebrewDate.IYAR, 10, shift = satToSun),
        ModernDay(HolidayKey.JABOTINSKY_DAY, "יום ז׳בוטינסקי", HebrewDate.TAMMUZ, 29, shift = satToSun),
        ModernDay(HolidayKey.BEN_GURION_DAY, "יום בן־גוריון", HebrewDate.KISLEV, 6, shift = friSatToSun),
        ModernDay(HolidayKey.RABIN_MEMORIAL_DAY, "יום הזיכרון ליצחק רבין", HebrewDate.CHESHVAN, 12, shift = friSatToThu),
        ModernDay(HolidayKey.SIGD, "חג הסיגד", HebrewDate.CHESHVAN, 29, shift = friSatToThu),
        ModernDay(HolidayKey.HEBREW_LANGUAGE_DAY, "יום השפה העברית", HebrewDate.TEVET, 21, shift = friSatToThu),
        ModernDay(HolidayKey.FAMILY_DAY, "יום המשפחה", HebrewDate.SHEVAT, 30),
        ModernDay(
            HolidayKey.SWORDS_OF_IRON_MEMORIAL_DAY, "יום הזיכרון לחללי מלחמת חרבות ברזל",
            HebrewDate.TISHREI, 24, firstYear = 5786, shift = satToSun,
        ),
    )
}
