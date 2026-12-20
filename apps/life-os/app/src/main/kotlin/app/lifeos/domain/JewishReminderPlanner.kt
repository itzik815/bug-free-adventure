package app.lifeos.domain

import app.lifeos.data.JewishReminderPrefs
import app.lifeos.data.PersonalDateEntity
import app.lifeos.data.PersonalDateKind
import app.lifeos.jewish.AnniversaryKind
import app.lifeos.jewish.Anniversaries
import app.lifeos.jewish.HebrewDate
import app.lifeos.jewish.HebrewFormat
import app.lifeos.jewish.HolidayCategory
import app.lifeos.jewish.HolidayKey
import app.lifeos.jewish.JewishCalendarEngine
import app.lifeos.jewish.Place
import app.lifeos.jewish.ZmanKey
import app.lifeos.jewish.ZmanimEngine
import app.lifeos.jewish.ZmanimSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** A notification to show at [at]. [key] is stable so re-planning never duplicates. */
data class PlannedReminder(val key: String, val at: Instant, val title: String, val text: String)

class JewishReminderPlanner(
    private val place: Place,
    inIsrael: Boolean,
    private val zmanimSettings: ZmanimSettings,
    private val prefs: JewishReminderPrefs,
    private val adarYahrzeitInAdar2: Boolean = false,
) {
    private val calendar = JewishCalendarEngine(inIsrael)
    private val zmanim = ZmanimEngine(zmanimSettings)
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

    private fun fmt(i: Instant?) = i?.atZone(place.zone)?.format(hhmm) ?: "–"

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Instant =
        ZonedDateTime.of(date, LocalTime.of(hour, minute), place.zone).toInstant()

    fun plan(now: Instant, days: Int, personal: List<PersonalDateEntity>): List<PlannedReminder> {
        val today = now.atZone(place.zone).toLocalDate()
        val out = ArrayList<PlannedReminder>()
        // Look one day ahead of the window too: "tomorrow is a fast" reminders fire the evening before.
        val range = calendar.range(today, today.plusDays(days.toLong()))
        for ((i, day) in range.withIndex()) {
            val date = day.date
            val z = zmanim.day(place, date, day)
            val tomorrow = range.getOrNull(i + 1) ?: calendar.day(date.plusDays(1))
            val tomorrowName = tomorrow.events.firstOrNull { it.category == HolidayCategory.YOM_TOV }?.title

            if (prefs.candleLighting && day.restDayTonight && !day.isRestDay) {
                val candle = z[ZmanKey.CANDLE_LIGHTING]?.displayTime(place.zone)?.toInstant()
                if (candle != null) {
                    val what = tomorrowName ?: "שבת"
                    out += PlannedReminder(
                        "candle-$date", candle.minusSeconds(prefs.candleMinutesBefore * 60L),
                        "הדלקת נרות בעוד ${prefs.candleMinutesBefore} דקות",
                        "$what · הדלקת נרות ב־${fmt(candle)} ב${place.name}",
                    )
                }
            }
            if (prefs.havdalah && day.havdalahTonight) {
                val h = z[ZmanKey.HAVDALAH]?.displayTime(place.zone)?.toInstant()
                if (h != null) {
                    out += PlannedReminder(
                        "havdalah-$date", h,
                        if (day.isShabbat) "צאת השבת" else "צאת החג",
                        "אפשר להבדיל · ${fmt(h)} ב${place.name}",
                    )
                }
            }
            if (prefs.erevChag && tomorrowName != null && !day.isRestDay) {
                val candle = z[ZmanKey.CANDLE_LIGHTING]?.displayTime(place.zone)?.toInstant()
                out += PlannedReminder(
                    "erev-$date", at(date, prefs.morningHour),
                    "הערב: $tomorrowName",
                    if (candle != null) "הדלקת נרות ב־${fmt(candle)}" else "חג שמח",
                )
            }
            if (prefs.fasts) {
                for (e in tomorrow.events.filter { it.category == HolidayCategory.FAST }) {
                    if (e.key == HolidayKey.TAANIT_BECHOROT) continue
                    val tz = zmanim.day(place, tomorrow.date, tomorrow)
                    if (e.key == HolidayKey.TISHA_BAV) {
                        // When the eve is Shabbat (נדחה), remind on Friday morning instead.
                        val remindDay = if (day.isRestDay) date.minusDays(1) else date
                        out += PlannedReminder(
                            "fast-${tomorrow.date}", at(remindDay, prefs.morningHour),
                            if (day.isRestDay) "במוצאי שבת מתחיל ${e.title}" else "הערב מתחיל ${e.title}",
                            "הצום מתחיל בשקיעה, ${fmt(z[ZmanKey.SUNSET]?.time)}, ומסתיים מחר ב־${fmt(tz[ZmanKey.FAST_ENDS]?.time)}",
                        )
                    } else if (e.key != HolidayKey.YOM_KIPPUR) {
                        out += PlannedReminder(
                            "fast-${tomorrow.date}", at(date, 20),
                            "מחר ${e.title}",
                            "הצום מתחיל ב־${fmt(tz[ZmanKey.FAST_BEGINS]?.time)} ומסתיים ב־${fmt(tz[ZmanKey.FAST_ENDS]?.time)}",
                        )
                    }
                }
            }
            if (prefs.roshChodesh) {
                val rc = day.events.firstOrNull { it.key == HolidayKey.ROSH_CHODESH }
                val wasYesterday = calendar.day(date.minusDays(1)).events.any { it.key == HolidayKey.ROSH_CHODESH }
                if (rc != null && !wasYesterday) {
                    out += PlannedReminder("rc-$date", at(date, prefs.morningHour), rc.title, "יעלה ויבוא בתפילה ובברכת המזון")
                }
            }
        }
        if (prefs.personalDates) out += personalReminders(today, personal)
        val end = now.plusSeconds(days * 86_400L)
        return out.filter { it.at.isAfter(now) && it.at.isBefore(end) }.sortedBy { it.at }
    }

    /**
     * When to remind about a yahrzeit that begins on the evening before [occ]. The memorial candle is lit before sunset,
     * so on Friday / erev Yom Tov the reminder comes before candle lighting, and never during Shabbat or Yom Tov.
     */
    private fun yahrzeitReminder(occ: LocalDate): Instant {
        val eve = occ.minusDays(1)
        val eveDay = calendar.day(eve)
        val base = at(eve, prefs.personalHour)
        val z = zmanim.day(place, eve, eveDay)
        return when {
            eveDay.isRestDay && eveDay.havdalahTonight -> z[ZmanKey.HAVDALAH]?.displayTime(place.zone)?.toInstant()?.let { maxOf(it, base) } ?: base
            eveDay.isRestDay -> at(eve.minusDays(1), prefs.morningHour)
            eveDay.restDayTonight -> z[ZmanKey.CANDLE_LIGHTING]?.displayTime(place.zone)?.toInstant()?.minusSeconds(3600)?.let { minOf(it, base) } ?: base
            else -> base
        }
    }

    /** Shabbat and Yom Tov periods from candle lighting until havdalah, starting within [days] of [from]. */
    fun restWindows(from: LocalDate, days: Int): List<Pair<Instant, Instant>> {
        val range = calendar.range(from.minusDays(3), from.plusDays(days.toLong() + 3))
        val out = ArrayList<Pair<Instant, Instant>>()
        var start: Instant? = null
        // If we start in the middle of a rest period, open the window at the previous sunset.
        for (d in range) {
            if (start == null && d.restDayTonight && !d.isRestDay) {
                start = zmanim.day(place, d.date, d)[ZmanKey.CANDLE_LIGHTING]?.time
            }
            if (start != null && d.isRestDay && d.havdalahTonight) {
                val end = zmanim.day(place, d.date, d)[ZmanKey.HAVDALAH]?.displayTime(place.zone)?.toInstant()
                if (end != null) out += start to end
                start = null
            }
        }
        return out
    }

    private fun personalReminders(today: LocalDate, personal: List<PersonalDateEntity>): List<PlannedReminder> {
        val out = ArrayList<PlannedReminder>()
        for (p in personal) {
            val original = HebrewDate(p.hebrewYear, p.hebrewMonth, p.hebrewDay)
            val kind = when (p.kind) {
                PersonalDateKind.BIRTHDAY -> AnniversaryKind.BIRTHDAY
                PersonalDateKind.WEDDING -> AnniversaryKind.WEDDING
                PersonalDateKind.YAHRZEIT -> AnniversaryKind.YAHRZEIT
            }
            // Search from yesterday so the "begins this evening" reminder of tomorrow's date is included.
            val occ = Anniversaries.next(kind, original, today, adarYahrzeitInAdar2) ?: continue
            val h = HebrewDate.of(occ)
            val n = Anniversaries.count(original, h.year)
            val dateText = HebrewFormat.dayMonth(h)
            when (p.kind) {
                PersonalDateKind.YAHRZEIT -> out += PlannedReminder(
                    "pd-${p.id}-${h.year}", yahrzeitReminder(occ),
                    "יארצייט: ${p.name}",
                    "מתחיל הערב, $dateText. מדליקים נר נשמה לפני השקיעה.",
                )
                PersonalDateKind.BIRTHDAY -> out += PlannedReminder(
                    "pd-${p.id}-${h.year}", at(occ, prefs.morningHour),
                    "יום הולדת עברי: ${p.name}", "היום $dateText · $n שנים",
                )
                PersonalDateKind.WEDDING -> out += PlannedReminder(
                    "pd-${p.id}-${h.year}", at(occ, prefs.morningHour),
                    "יום נישואין עברי: ${p.name}", "היום $dateText · $n שנים",
                )
            }
            if (p.remindDaysBefore > 0) {
                val label = when (p.kind) {
                    PersonalDateKind.YAHRZEIT -> "היארצייט של ${p.name}"
                    PersonalDateKind.BIRTHDAY -> "יום ההולדת העברי של ${p.name}"
                    PersonalDateKind.WEDDING -> "יום הנישואין העברי של ${p.name}"
                }
                val days = p.remindDaysBefore
                out += PlannedReminder(
                    "pd-${p.id}-${h.year}-adv", at(occ.minusDays(days.toLong()), prefs.morningHour),
                    if (days == 1) "מחר: $label" else "בעוד $days ימים: $label",
                    "$dateText (${occ.dayOfMonth}.${occ.monthValue})",
                )
            }
        }
        return out
    }
}
