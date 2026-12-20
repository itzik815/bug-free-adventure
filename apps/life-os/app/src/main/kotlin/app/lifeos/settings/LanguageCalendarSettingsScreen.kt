package app.lifeos.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lifeos.data.AppSettings
import app.lifeos.data.CalendarMode
import app.lifeos.data.JewishReminderPrefs
import app.lifeos.jewish.DawnOpinion
import app.lifeos.jewish.DayOpinion
import app.lifeos.jewish.HavdalahOpinion
import app.lifeos.jewish.HebrewDate
import app.lifeos.jewish.HebrewFormat
import app.lifeos.jewish.JewishUi
import app.lifeos.jewish.NightfallOpinion
import app.lifeos.jewish.PlacePicker
import app.lifeos.jewish.ZmanimSettings
import app.lifeos.ui.ChipChoice
import app.lifeos.ui.Fmt
import app.lifeos.ui.LifeCard
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Segmented
import app.lifeos.ui.SwitchRow
import app.lifeos.ui.appSettings
import app.lifeos.ui.container
import app.lifeos.ui.write
import java.time.DayOfWeek
import java.time.LocalDate

/** "שפה ולוח שנה": every language, calendar, zmanim and Jewish-reminder preference in one place. */
@Composable
fun LanguageCalendarSettingsScreen(back: () -> Unit) {
    val s = appSettings() ?: return
    val c = container()
    var picking by remember { mutableStateOf(false) }
    fun set(f: (AppSettings) -> AppSettings) = c.write { settings.update(f) }
    fun z(f: (ZmanimSettings) -> ZmanimSettings) = set { it.copy(zmanim = f(it.zmanim)) }
    fun r(f: (JewishReminderPrefs) -> JewishReminderPrefs) = set { it.copy(jewishReminders = f(it.jewishReminders)) }

    ScreenScaffold("שפה ולוח שנה", onBack = back) { pad ->
        ScrollColumn(pad) {
            // Live preview of the chosen display.
            val today = LocalDate.now(s.place.zone)
            LifeCard {
                Text("היום", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (s.calendarMode) {
                    CalendarMode.GREGORIAN -> Text(Fmt.long(today), style = MaterialTheme.typography.titleLarge)
                    CalendarMode.HEBREW -> Text(HebrewFormat.full(JewishUi.hebrewToday(s)), style = MaterialTheme.typography.titleLarge)
                    CalendarMode.COMBINED -> {
                        Text(Fmt.long(today), style = MaterialTheme.typography.titleLarge)
                        Text(HebrewFormat.full(JewishUi.hebrewToday(s)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }

            SectionTitle("שפה")
            LifeCard {
                Text("עברית", style = MaterialTheme.typography.titleMedium)
                Text("כל האפליקציה בעברית ומימין לשמאל. תאריכים, חודשים ומספרים עבריים מוצגים בכתיב המקובל (י״ד באדר ב׳ תשפ״ו).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            SectionTitle("לוח שנה")
            LifeCard {
                Label("תצוגה")
                Segmented(CalendarMode.entries, s.calendarMode, { it.label }, { m -> set { it.copy(calendarMode = m) } })
                Label("השבוע מתחיל ביום")
                Segmented(listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), s.weekStart, { "יום " + Fmt.dayName(it) }, { d -> set { it.copy(weekStart = d) } })
                Label("לוח חגים")
                Segmented(listOf<Boolean?>(null, true, false), s.israelCalendar, {
                    when (it) { null -> "לפי המקום"; true -> "ארץ ישראל"; false -> "חוץ לארץ" }
                }, { v -> set { it.copy(israelCalendar = v) } })
                Hint(if (s.inIsrael) "יום טוב אחד, שמחת תורה בשמיני עצרת, פרשות לפי ארץ ישראל." else "יום טוב שני של גלויות, פרשות לפי חוץ לארץ.")
                HorizontalDivider()
                SwitchRow("התאריך העברי מתחלף בשקיעה", s.hebrewDateAfterSunset, { v -> set { it.copy(hebrewDateAfterSunset = v) } },
                    "אחרי השקיעה מוצג כבר התאריך העברי של מחר")
                SwitchRow("פרשת השבוע", s.showParsha, { v -> set { it.copy(showParsha = v) } })
                SwitchRow("ספירת העומר", s.showOmer, { v -> set { it.copy(showOmer = v) } })
                SwitchRow("ימי זיכרון וימים לאומיים", s.showNational, { v -> set { it.copy(showNational = v) } }, "יום השואה, יום הזיכרון, יום העצמאות ועוד")
                SwitchRow("ימים מיוחדים", s.showMinor, { v -> set { it.copy(showMinor = v) } }, "ל״ג בעומר, ט״ו בשבט, ט״ו באב, שבתות מיוחדות")
            }

            SectionTitle("מקום ושיטת חישוב הזמנים")
            LifeCard(onClick = { picking = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.place.name, style = MaterialTheme.typography.titleMedium)
                        Hint("הזמנים וההדלקה מחושבים לפי המקום הזה")
                    }
                    Text("החלפה", color = MaterialTheme.colorScheme.primary)
                }
            }
            LifeCard {
                Label("שעות זמניות (ק״ש ותפילה)")
                ChipChoice(DayOpinion.entries, s.zmanim.dayOpinion, { it.label }, { v -> z { it.copy(dayOpinion = v) } })
                Hint(s.zmanim.dayOpinion.detail)
                Label("עלות השחר")
                ChipChoice(DawnOpinion.entries, s.zmanim.dawn, { it.label }, { v -> z { it.copy(dawn = v) } })
                Label("צאת הכוכבים")
                ChipChoice(NightfallOpinion.entries, s.zmanim.nightfall, { it.label }, { v -> z { it.copy(nightfall = v) } })
                Label("צאת שבת וחג")
                ChipChoice(HavdalahOpinion.entries, s.zmanim.havdalah, { it.label }, { v -> z { it.copy(havdalah = v) } })
                Label("הדלקת נרות לפני השקיעה")
                ChipChoice(listOf<Int?>(null, 18, 20, 22, 30, 40), s.zmanim.candleMinutesOverride, {
                    if (it == null) "מנהג המקום (${s.place.candleMinutes})" else "$it דק׳"
                }, { v -> z { it.copy(candleMinutesOverride = v) } })
                SwitchRow("חישוב לפי גובה המקום", s.zmanim.useElevation, { v -> z { it.copy(useElevation = v) } },
                    "כבוי: שקיעה וזריחה בגובה פני הים, כמו ברוב הלוחות")
            }

            SectionTitle("תזכורות יהודיות")
            val jr = s.jewishReminders
            LifeCard {
                SwitchRow("שקט בשבת ובחג", s.shabbatQuiet, { v -> set { it.copy(shabbatQuiet = v) } }, "בלי התראות מהדלקת נרות ועד צאת השבת או החג")
                SwitchRow("הדלקת נרות", jr.candleLighting, { v -> r { it.copy(candleLighting = v) } })
                if (jr.candleLighting) ChipChoice(listOf(15, 30, 45, 60, 120), jr.candleMinutesBefore, { "$it דק׳ לפני" }, { v -> r { it.copy(candleMinutesBefore = v) } })
                SwitchRow("צאת שבת וחג (הבדלה)", jr.havdalah, { v -> r { it.copy(havdalah = v) } })
                SwitchRow("ערב חג", jr.erevChag, { v -> r { it.copy(erevChag = v) } })
                SwitchRow("צומות", jr.fasts, { v -> r { it.copy(fasts = v) } }, "תזכורת לפני שהצום מתחיל")
                SwitchRow("ראש חודש", jr.roshChodesh, { v -> r { it.copy(roshChodesh = v) } })
                SwitchRow("ימי הולדת, נישואין ויארצייט", jr.personalDates, { v -> r { it.copy(personalDates = v) } })
                Label("שעת תזכורת בוקר")
                ChipChoice(listOf(7, 8, 9, 10, 12), jr.morningHour, { Fmt.minutesOfDay(it * 60) }, { v -> r { it.copy(morningHour = v) } })
                Label("שעת תזכורת ערב ליארצייט")
                ChipChoice(listOf(17, 18, 19, 20, 21), jr.personalHour, { Fmt.minutesOfDay(it * 60) }, { v -> r { it.copy(personalHour = v) } })
            }

            SectionTitle("יארצייט באדר")
            LifeCard {
                SwitchRow("בשנה מעוברת: באדר ב׳", s.adarYahrzeitInAdar2, { v -> set { it.copy(adarYahrzeitInAdar2 = v) } },
                    "יארצייט של מי שנפטר באדר בשנה רגילה. ברירת המחדל: אדר א׳. יש שנוהגים באדר ב׳ או בשניהם.")
                val leap = (HebrewDate.of(LocalDate.now()).year..HebrewDate.of(LocalDate.now()).year + 3).firstOrNull { HebrewDate.isLeapYear(it) }
                if (leap != null) Hint("השנה המעוברת הקרובה: ${HebrewFormat.year(leap)}")
            }
            Text("החגים, הפרשות והזמנים נבדקו מול Hebcal על כל יום בשנים 2024–2035.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 24.dp))
        }
    }
    if (picking) PlacePicker(c, s.placeId) { picking = false }
}

@Composable
internal fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))

@Composable
internal fun Hint(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
