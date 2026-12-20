package app.lifeos.widget

import app.lifeos.data.AppSettings
import app.lifeos.data.Priority
import app.lifeos.domain.Snapshot
import app.lifeos.jewish.HebrewFormat
import app.lifeos.jewish.HolidayCategory
import app.lifeos.jewish.JewishUi
import app.lifeos.jewish.ZmanKey
import app.lifeos.jewish.ZmanimEngine
import app.lifeos.ui.Fmt
import app.lifeos.ui.ltr
import java.time.DayOfWeek

/** What the home-screen widget shows. Pure, so it is tested on the JVM. */
data class WidgetData(
    val hebrewDate: String,
    val gregorian: String,
    /** Holidays, omer, parsha – one line, may be empty. */
    val jewishLine: String,
    /** e.g. "הדלקת נרות הערב" + "16:01"; null when nothing relevant. */
    val timeLabel: String?,
    val timeValue: String?,
    val items: List<String>,
    val more: Int,
)

object WidgetContent {
    const val MAX_ITEMS = 3

    fun build(s: AppSettings, snap: Snapshot): WidgetData {
        val today = snap.today
        val engine = JewishUi.engine(s)
        val day = engine.day(today)
        val shabbat = (0L..6L).map { today.plusDays(it) }.first { it.dayOfWeek == DayOfWeek.SATURDAY }
        val parsha = if (s.showParsha) engine.day(shabbat).parsha else null
        val events = JewishUi.visible(day, s).filter { it.category != HolidayCategory.SPECIAL_SHABBAT }.map { it.title }
        val omer = if (s.showOmer) day.omer?.let { "$it לעומר" } else null
        val jewishLine = (events + listOfNotNull(omer) + listOfNotNull(parsha?.let { "פרשת $it" })).joinToString(" · ")

        val ze = ZmanimEngine(s.zmanim)
        val zone = s.place.zone
        val (label, time) = when {
            day.havdalahTonight -> (if (today.dayOfWeek == DayOfWeek.SATURDAY) "צאת השבת" else "צאת החג") to
                ze.day(s.place, today, day)[ZmanKey.HAVDALAH]?.displayTime(zone)
            day.restDayTonight -> "הדלקת נרות הערב" to ze.day(s.place, today, day)[ZmanKey.CANDLE_LIGHTING]?.displayTime(zone)
            !today.isAfter(shabbat.minusDays(1)) -> shabbat.minusDays(1).let { f ->
                "הדלקת נרות ביום שישי" to ze.day(s.place, f, engine.day(f))[ZmanKey.CANDLE_LIGHTING]?.displayTime(zone)
            }
            else -> null to null
        }

        val from = today.atStartOfDay(snap.zone).toInstant().toEpochMilli()
        val to = today.plusDays(1).atStartOfDay(snap.zone).toInstant().toEpochMilli()
        val evs = snap.events.filter { it.startMillis < to && it.endMillis > from }.sortedBy { it.startMillis }
            .map { (if (it.allDay) "כל היום" else ltr(Fmt.time(it.startMillis, snap.zone))) + "  " + it.title }
        val tasks = snap.tasks.filter { !it.done && it.dueDate != null && it.dueDate <= today.toEpochDay() }
            .sortedWith(compareByDescending<app.lifeos.data.TaskEntity> { it.dueDate!! < today.toEpochDay() }
                .thenByDescending { it.priority }.thenBy { it.dueMinutes ?: 9999 })
            .map { t ->
                "☐ " + t.title + when {
                    t.dueDate!! < today.toEpochDay() -> " (באיחור)"
                    t.priority == Priority.HIGH -> " (דחוף)"
                    else -> ""
                }
            }
        val all = evs + tasks
        return WidgetData(
            hebrewDate = HebrewFormat.full(JewishUi.hebrewToday(s, snap.now)),
            gregorian = (if (today.dayOfWeek == DayOfWeek.SATURDAY) "שבת" else "יום " + Fmt.dayName(today.dayOfWeek)) + ", " + Fmt.dayMonth(today),
            jewishLine = jewishLine,
            timeLabel = time?.let { label },
            timeValue = time?.let { ltr(Fmt.time(it.toLocalTime())) },
            items = all.take(MAX_ITEMS),
            more = (all.size - MAX_ITEMS).coerceAtLeast(0),
        )
    }
}
