package app.lifeos.jewish

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lifeos.data.AppSettings
import app.lifeos.data.PersonalDateEntity
import app.lifeos.data.PersonalDateKind
import app.lifeos.ui.ChipChoice
import app.lifeos.ui.DateField
import app.lifeos.ui.EmptyState
import app.lifeos.ui.Field
import app.lifeos.ui.Fmt
import app.lifeos.ui.FormSheet
import app.lifeos.ui.LifeCard
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Segmented
import app.lifeos.ui.SwitchRow
import app.lifeos.ui.appSettings
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.label
import app.lifeos.ui.write
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Hebrew birthdays, Hebrew wedding anniversaries and yahrzeits. */
@Composable
fun PersonalDatesScreen(back: () -> Unit) {
    val s = appSettings() ?: return
    val c = container()
    val list by collect(initial = emptyList<PersonalDateEntity>()) { db.personalDates().all() }
    var editing by remember { mutableStateOf<PersonalDateEntity?>(null) }
    val today = LocalDate.now(s.place.zone)

    ScreenScaffold("תאריכים עבריים", onBack = back, fab = {
        ExtendedFloatingActionButton(onClick = { editing = blank(PersonalDateKind.BIRTHDAY) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("הוספה") })
    }) { pad ->
        ScrollColumn(pad) {
            Text("ימי הולדת, ימי נישואין ויארצייט לפי התאריך העברי. התזכורות מחושבות מחדש כל שנה, כולל אדר בשנה מעוברת.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (list.isEmpty()) EmptyState("עוד אין תאריכים", "מוסיפים תאריך לועזי (ואם זה היה אחרי השקיעה) או תאריך עברי, והאפליקציה תזכיר בכל שנה.", "הוספת תאריך") { editing = blank(PersonalDateKind.BIRTHDAY) }
            PersonalDateKind.entries.forEach { kind ->
                val items = list.filter { it.kind == kind }
                    .map { it to Anniversaries.next(JewishUi.kindOf(it.kind), it.hebrew, today, s.adarYahrzeitInAdar2) }
                    .sortedBy { it.second ?: LocalDate.MAX }
                if (items.isNotEmpty()) {
                    SectionTitle(kind.label)
                    items.forEach { (p, next) -> PersonalRow(p, next, today) { editing = p } }
                }
            }
        }
    }
    editing?.let { p ->
        PersonalEditor(p, s,
            onDismiss = { editing = null },
            onSave = { e -> c.write { if (e.id == 0L) db.personalDates().insert(e) else db.personalDates().update(e) }; editing = null },
            onDelete = if (p.id != 0L) ({ c.write { db.personalDates().delete(p) }; editing = null }) else null)
    }
}

private val PersonalDateEntity.hebrew get() = HebrewDate(hebrewYear, hebrewMonth, hebrewDay)

private fun blank(kind: PersonalDateKind) = PersonalDateEntity(
    kind = kind, name = "", gregorianDate = LocalDate.now().toEpochDay(), afterSunset = false,
    hebrewYear = 0, hebrewMonth = 0, hebrewDay = 0,
)

@Composable
private fun PersonalRow(p: PersonalDateEntity, next: LocalDate?, today: LocalDate, onClick: () -> Unit) {
    LifeCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium)
                Text(HebrewFormat.full(p.hebrew), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
            }
            if (next != null) Column(horizontalAlignment = Alignment.End) {
                val days = ChronoUnit.DAYS.between(today, next)
                Text(when (days) { 0L -> "היום"; 1L -> "מחר"; else -> "בעוד $days ימים" }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(Fmt.dayMonth(next) + " · " + HebrewFormat.dayMonth(HebrewDate.of(next)), style = MaterialTheme.typography.bodySmall)
                if (p.kind != PersonalDateKind.YAHRZEIT) {
                    val n = Anniversaries.count(p.hebrew, HebrewDate.of(next).year)
                    Text(if (p.kind == PersonalDateKind.BIRTHDAY) "גיל $n" else "$n שנים", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (p.kind == PersonalDateKind.YAHRZEIT && next != null) {
            Text("היארצייט מתחיל בערב ${Fmt.dayMonth(next.minusDays(1))} עם השקיעה", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PersonalEditor(initial: PersonalDateEntity, s: AppSettings, onDismiss: () -> Unit, onSave: (PersonalDateEntity) -> Unit, onDelete: (() -> Unit)?) {
    var kind by remember { mutableStateOf(initial.kind) }
    var name by remember { mutableStateOf(initial.name) }
    var byHebrew by remember { mutableStateOf(false) }
    var greg by remember { mutableStateOf(LocalDate.ofEpochDay(initial.gregorianDate)) }
    var afterSunset by remember { mutableStateOf(initial.afterSunset) }
    val start = if (initial.hebrewYear > 0) initial.hebrew else HebrewDate.of(LocalDate.now())
    var hYear by remember { mutableStateOf(start.year.toString()) }
    var hMonth by remember { mutableStateOf(start.month) }
    var hDay by remember { mutableStateOf(start.day) }
    var remind by remember { mutableStateOf(initial.remindDaysBefore) }
    var notes by remember { mutableStateOf(initial.notes) }

    // The Hebrew date the entry resolves to, and the Gregorian date stored with it.
    val resolved: Pair<HebrewDate, LocalDate>? = if (!byHebrew) {
        Anniversaries.hebrewDateOf(greg, afterSunset) to greg
    } else {
        val y = hYear.toIntOrNull()
        if (y == null || y !in 3800..6000) null else {
            val m = if (hMonth == HebrewDate.ADAR_II && !HebrewDate.isLeapYear(y)) HebrewDate.ADAR else hMonth
            val maxDay = HebrewDate.daysInMonth(y, m)
            if (hDay > maxDay) null else HebrewDate(y, m, hDay).let { it to it.toLocalDate() }
        }
    }

    FormSheet(if (initial.id == 0L) "תאריך חדש" else "עריכה", onDismiss = onDismiss, saveEnabled = name.isNotBlank() && resolved != null, onDelete = onDelete,
        onSave = {
            val (h, g) = resolved!!
            onSave(initial.copy(kind = kind, name = name.trim(), gregorianDate = g.toEpochDay(), afterSunset = afterSunset && !byHebrew,
                hebrewYear = h.year, hebrewMonth = h.month, hebrewDay = h.day, remindDaysBefore = remind, notes = notes.trim()))
        }) {
        ChipChoice(PersonalDateKind.entries, kind, { it.label }, { kind = it })
        Field(name, { name = it }, if (kind == PersonalDateKind.YAHRZEIT) "שם הנפטר/ת" else if (kind == PersonalDateKind.WEDDING) "בני הזוג" else "שם")
        Segmented(listOf(false, true), byHebrew, { if (it) "לפי תאריך עברי" else "לפי תאריך לועזי" }, { byHebrew = it })
        if (!byHebrew) {
            DateField(if (kind == PersonalDateKind.YAHRZEIT) "תאריך הפטירה" else if (kind == PersonalDateKind.WEDDING) "תאריך החתונה" else "תאריך הלידה", greg, { d -> d?.let { greg = it } }, clearable = false)
            SwitchRow("אחרי השקיעה", afterSunset, { afterSunset = it }, "אחרי השקיעה התאריך העברי כבר של היום הבא")
        } else {
            Field(hYear, { hYear = it.filter(Char::isDigit).take(4) }, "שנה עברית (למשל 5785)", keyboard = KeyboardType.Number,
                supporting = hYear.toIntOrNull()?.let { HebrewFormat.year(it) })
            val y = hYear.toIntOrNull()?.takeIf { it in 3800..6000 } ?: start.year
            val months = HebrewDate.monthsInYear(y)
            Text("חודש", style = MaterialTheme.typography.labelLarge)
            ChipChoice(months, hMonth.takeIf { it in months } ?: HebrewDate.ADAR, { HebrewFormat.monthName(y, it) }, { hMonth = it })
            Text("יום", style = MaterialTheme.typography.labelLarge)
            ChipChoice((1..30).toList(), hDay, { HebrewFormat.numberPlain(it) }, { hDay = it })
        }
        Text(
            resolved?.let { (h, g) -> "תאריך עברי: ${HebrewFormat.full(h)}" + if (byHebrew) " · ${Fmt.short(g)}" else "" } ?: "התאריך הזה לא קיים בשנה שנבחרה",
            style = MaterialTheme.typography.titleSmall,
            color = if (resolved == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        )
        if (kind == PersonalDateKind.YAHRZEIT && resolved != null && (resolved.first.month == HebrewDate.ADAR)) {
            Text(if (s.adarYahrzeitInAdar2) "בשנה מעוברת: באדר ב׳ (לפי ההגדרה)" else "בשנה מעוברת: באדר א׳. אפשר לשנות בהגדרות ״שפה ולוח שנה״.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("תזכורת", style = MaterialTheme.typography.labelLarge)
        ChipChoice(listOf(0, 1, 3, 7), remind, { when (it) { 0 -> "ביום עצמו"; 1 -> "יום לפני"; else -> "$it ימים לפני" } }, { remind = it })
        Field(notes, { notes = it }, "הערות", singleLine = false)
    }
}
