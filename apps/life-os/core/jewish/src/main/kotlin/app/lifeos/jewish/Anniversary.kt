package app.lifeos.jewish

import java.time.LocalDate

enum class AnniversaryKind { BIRTHDAY, WEDDING, YAHRZEIT }

/**
 * Hebrew anniversaries, following the rules in Reingold & Dershowitz, "Calendrical Calculations"
 * (the same rules Hebcal uses; verified against Hebcal in the tests).
 */
object Anniversaries {

    /** The original Hebrew date of an event that happened on [gregorian], [afterSunset] meaning in the evening. */
    fun hebrewDateOf(gregorian: LocalDate, afterSunset: Boolean): HebrewDate =
        HebrewDate.of(if (afterSunset) gregorian.plusDays(1) else gregorian)

    /** Daytime Gregorian date of the anniversary in Hebrew year [year]. It begins at sunset the evening before. */
    fun occurrence(kind: AnniversaryKind, original: HebrewDate, year: Int, adarYahrzeitInAdar2: Boolean = false): LocalDate? {
        if (year <= original.year) return null
        return when (kind) {
            AnniversaryKind.YAHRZEIT ->
                if (adarYahrzeitInAdar2 && original.month == HebrewDate.ADAR && !original.isLeapYear && HebrewDate.isLeapYear(year))
                    // Custom of some communities: a yahrzeit from an ordinary Adar is kept in Adar II.
                    HebrewDate.gregorianWithOverflow(year, HebrewDate.ADAR_II, original.day)
                else yahrzeit(original, year)
            AnniversaryKind.BIRTHDAY, AnniversaryKind.WEDDING -> birthday(original, year)
        }
    }

    /** Next occurrence on or after [from] (by daytime date). */
    fun next(kind: AnniversaryKind, original: HebrewDate, from: LocalDate, adarYahrzeitInAdar2: Boolean = false): LocalDate? {
        val hy = HebrewDate.of(from).year
        for (y in hy..hy + 2) {
            val d = occurrence(kind, original, y, adarYahrzeitInAdar2) ?: continue
            if (!d.isBefore(from)) return d
        }
        return null
    }

    /** Which anniversary number falls in Hebrew year [year] (1st yahrzeit, 30th birthday ...). */
    fun count(original: HebrewDate, year: Int) = year - original.year

    private fun birthday(b: HebrewDate, year: Int): LocalDate =
        if (b.month == HebrewDate.lastMonthOfYear(b.year)) {
            // Born in Adar (ordinary year) or Adar II: celebrate in the last month of the year.
            HebrewDate.gregorianWithOverflow(year, HebrewDate.lastMonthOfYear(year), b.day)
        } else {
            HebrewDate.gregorianWithOverflow(year, normalizeMonth(b.month, year), b.day)
        }

    private fun yahrzeit(d: HebrewDate, year: Int): LocalDate = when {
        d.month == HebrewDate.CHESHVAN && d.day == 30 && !HebrewDate.isCheshvanLong(d.year + 1) ->
            HebrewDate(year, HebrewDate.KISLEV, 1).toLocalDate().minusDays(1)
        d.month == HebrewDate.KISLEV && d.day == 30 && HebrewDate.isKislevShort(d.year + 1) ->
            HebrewDate(year, HebrewDate.TEVET, 1).toLocalDate().minusDays(1)
        d.month == HebrewDate.ADAR_II ->
            HebrewDate.gregorianWithOverflow(year, HebrewDate.lastMonthOfYear(year), d.day)
        d.month == HebrewDate.ADAR && d.day == 30 && !HebrewDate.isLeapYear(year) ->
            HebrewDate.gregorianWithOverflow(year, HebrewDate.SHEVAT, 30)
        else -> HebrewDate.gregorianWithOverflow(year, normalizeMonth(d.month, year), d.day)
    }

    private fun normalizeMonth(month: Int, year: Int) =
        if (month == HebrewDate.ADAR_II && !HebrewDate.isLeapYear(year)) HebrewDate.ADAR else month
}
