package app.lifeos.calendar

import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lifeos.Routes
import app.lifeos.data.AppSettings
import app.lifeos.data.CalendarMode
import app.lifeos.data.EventEntity
import app.lifeos.data.PersonalDateEntity
import app.lifeos.data.Priority
import app.lifeos.data.TaskEntity
import app.lifeos.domain.Conflicts
import app.lifeos.domain.TimeBlock
import app.lifeos.integrations.ExternalEvent
import app.lifeos.jewish.HebrewDate
import app.lifeos.jewish.HebrewFormat
import app.lifeos.jewish.HolidayCategory
import app.lifeos.jewish.JewishDay
import app.lifeos.jewish.JewishUi
import app.lifeos.jewish.ZmanKey
import app.lifeos.jewish.ZmanimEngine
import app.lifeos.ui.Fmt
import app.lifeos.ui.LifeCard
import app.lifeos.ui.LocalExtra
import app.lifeos.ui.Pill
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.Segmented
import app.lifeos.ui.ltr
import app.lifeos.ui.FormSheet
import app.lifeos.ui.label
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

enum class CalView(val label: String) { MONTH("חודש"), WEEK("שבוע"), DAY("יום") }

/** Everything shown for one day. */
private data class DayData(
    val date: LocalDate,
    val jewish: JewishDay,
    val events: List<EventEntity>,
    val tasks: List<TaskEntity>,
    val external: List<ExternalEvent>,
    val personal: List<Pair<PersonalDateEntity, Int>>,
)

@Composable
fun CalendarScreen(open: (String) -> Unit, vm: CalendarViewModel = viewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val s = settings ?: return
    val events by vm.events.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val personal by vm.personal.collectAsStateWithLifecycle()
    val external by vm.external.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(CalView.MONTH) }
    var anchorDay by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    val anchor = LocalDate.ofEpochDay(anchorDay)
    var editing by remember { mutableStateOf<EventEntity?>(null) }
    val zone = ZoneId.systemDefault()
    val engine = remember(s.inIsrael) { JewishUi.engine(s) }

    // The visible span drives what is loaded.
    val (from, to) = when (view) {
        CalView.MONTH -> monthGrid(anchor, s).let { it.first().first() to it.last().last() }
        CalView.WEEK -> weekStart(anchor, s.weekStart).let { it to it.plusDays(6) }
        CalView.DAY -> anchor to anchor
    }
    LaunchedEffect(from, to) { vm.setRange(from.minusDays(1), to.plusDays(1)) }
    val personalMap = remember(personal, from, to, s) { JewishUi.personalIn(personal, from, to, s) }

    fun dayData(d: LocalDate): DayData {
        val start = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return DayData(
            d, engine.day(d),
            events.filter { it.startMillis < end && it.endMillis > start },
            tasks.filter { it.dueDate == d.toEpochDay() },
            external.filter { it.begin < end && it.end > start },
            personalMap[d].orEmpty(),
        )
    }

    ScreenScaffold(
        title = "לוח שנה",
        actions = {
            TextButton(onClick = { anchorDay = LocalDate.now().toEpochDay() }) { Text("היום") }
            IconButton(onClick = { open(Routes.ZMANIM) }) { Icon(Icons.Default.WbTwilight, contentDescription = "זמני היום") }
        },
        fab = {
            ExtendedFloatingActionButton(
                onClick = { editing = newEvent(anchor, zone) },
                icon = { Icon(Icons.Default.Add, null) }, text = { Text("אירוע") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        ScrollColumn(pad) {
            // The display-mode switch: Gregorian / Hebrew / combined. Always visible, changes instantly.
            Segmented(CalendarMode.entries, s.calendarMode, { it.label }, { vm.setMode(it) })
            Segmented(CalView.entries, view, { it.label }, { view = it })
            Header(anchor, view, s) { delta -> anchorDay = shift(anchor, view, s, delta).toEpochDay() }
            when (view) {
                CalView.MONTH -> {
                    MonthGrid(anchor, s, ::dayData) { anchorDay = it.toEpochDay() }
                    DayDetails(dayData(anchor), s, zone, onEdit = { editing = it }, onToggle = vm::toggleTask, onNew = { editing = newEvent(anchor, zone) })
                }
                CalView.WEEK -> {
                    val start = weekStart(anchor, s.weekStart)
                    (0..6).map { start.plusDays(it.toLong()) }.forEach { d ->
                        WeekRow(dayData(d), s, zone, selected = d == anchor, onClick = { anchorDay = d.toEpochDay(); view = CalView.DAY })
                    }
                }
                CalView.DAY -> {
                    val data = dayData(anchor)
                    DayDetails(data, s, zone, onEdit = { editing = it }, onToggle = vm::toggleTask, onNew = { editing = newEvent(anchor, zone) }, compact = true)
                    Timeline(data, zone, onEdit = { editing = it }, onMove = { e, m -> vm.move(e, m) })
                }
            }
        }
    }
    editing?.let { e ->
        EventEditor(e, events, zone, onDismiss = { editing = null }, onSave = { vm.save(it); editing = null },
            onDelete = if (e.id != 0L) ({ vm.delete(e); editing = null }) else null)
    }
}

private fun newEvent(d: LocalDate, zone: ZoneId): EventEntity {
    val start = d.atTime(java.time.LocalTime.now().withMinute(0).withSecond(0).withNano(0).plusHours(1).let { if (it.hour == 0) java.time.LocalTime.of(9, 0) else it })
        .atZone(zone).toInstant().toEpochMilli()
    return EventEntity(title = "", startMillis = start, endMillis = start + 3_600_000, reminderMinutes = 30)
}

fun weekStart(d: LocalDate, first: DayOfWeek): LocalDate = d.with(TemporalAdjusters.previousOrSame(first))

/** Weeks (rows of 7 dates) covering the visible month in the current mode. */
private fun monthGrid(anchor: LocalDate, s: AppSettings): List<List<LocalDate>> {
    val (first, last) = monthBounds(anchor, s)
    val start = weekStart(first, s.weekStart)
    val out = ArrayList<List<LocalDate>>()
    var d = start
    while (!d.isAfter(last)) { out += (0..6).map { d.plusDays(it.toLong()) }; d = d.plusDays(7) }
    return out
}

private fun monthBounds(anchor: LocalDate, s: AppSettings): Pair<LocalDate, LocalDate> =
    if (s.calendarMode == CalendarMode.HEBREW) {
        val h = HebrewDate.of(anchor)
        val first = HebrewDate(h.year, h.month, 1).toLocalDate()
        first to first.plusDays(HebrewDate.daysInMonth(h.year, h.month) - 1L)
    } else YearMonth.from(anchor).let { it.atDay(1) to it.atEndOfMonth() }

private fun shift(anchor: LocalDate, view: CalView, s: AppSettings, delta: Int): LocalDate = when (view) {
    CalView.DAY -> anchor.plusDays(delta.toLong())
    CalView.WEEK -> anchor.plusWeeks(delta.toLong())
    CalView.MONTH -> if (s.calendarMode == CalendarMode.HEBREW) {
        val h = HebrewDate.of(anchor)
        val (y, m) = if (delta > 0) JewishUi.nextMonth(h.year, h.month) else JewishUi.prevMonth(h.year, h.month)
        HebrewDate(y, m, 1).toLocalDate()
    } else anchor.withDayOfMonth(1).plusMonths(delta.toLong())
}

@Composable
private fun Header(anchor: LocalDate, view: CalView, s: AppSettings, onShift: (Int) -> Unit) {
    val (title, subtitle) = when (view) {
        CalView.MONTH -> {
            val (a, b) = monthBounds(anchor, s)
            val ha = HebrewDate.of(a); val hb = HebrewDate.of(b)
            val hebrewSpan = if (ha.month == hb.month) HebrewFormat.monthYear(ha.year, ha.month)
            else "${HebrewFormat.monthName(ha.year, ha.month)} – ${HebrewFormat.monthYear(hb.year, hb.month)}"
            when (s.calendarMode) {
                CalendarMode.GREGORIAN -> Fmt.month(YearMonth.from(anchor)) to null
                CalendarMode.HEBREW -> HebrewFormat.monthYear(ha.year, ha.month) to null
                CalendarMode.COMBINED -> Fmt.month(YearMonth.from(anchor)) to hebrewSpan
            }
        }
        CalView.WEEK -> {
            val st = weekStart(anchor, s.weekStart); val en = st.plusDays(6)
            dateLabel(st, s, short = true) + " – " + dateLabel(en, s, short = true) to null
        }
        CalView.DAY -> primaryLong(anchor, s) to secondaryLong(anchor, s)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // RTL: "previous" is on the right and points right.
        IconButton(onClick = { onShift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "הקודם") }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
        }
        IconButton(onClick = { onShift(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "הבא") }
    }
}

private fun primaryLong(d: LocalDate, s: AppSettings) = when (s.calendarMode) {
    CalendarMode.HEBREW -> "יום ${Fmt.dayName(d.dayOfWeek)}, ${HebrewFormat.full(HebrewDate.of(d))}"
    else -> Fmt.long(d)
}

private fun secondaryLong(d: LocalDate, s: AppSettings) = when (s.calendarMode) {
    CalendarMode.COMBINED -> HebrewFormat.full(HebrewDate.of(d))
    else -> null
}

private fun dateLabel(d: LocalDate, s: AppSettings, short: Boolean): String = when (s.calendarMode) {
    CalendarMode.GREGORIAN -> if (short) Fmt.dayMonth(d) else Fmt.long(d)
    CalendarMode.HEBREW -> HebrewFormat.dayMonth(HebrewDate.of(d))
    CalendarMode.COMBINED -> "${Fmt.dayMonth(d)} · ${HebrewFormat.dayMonth(HebrewDate.of(d))}"
}

@Composable
private fun MonthGrid(anchor: LocalDate, s: AppSettings, data: (LocalDate) -> DayData, onSelect: (LocalDate) -> Unit) {
    val weeks = monthGrid(anchor, s)
    val (first, last) = monthBounds(anchor, s)
    val today = LocalDate.now()
    val x = LocalExtra.current
    LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            weeks.first().forEach { d ->
                Text(Fmt.dayLetter(d.dayOfWeek), Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (d.dayOfWeek == DayOfWeek.SATURDAY) x.shabbat else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                week.forEach { d ->
                    val inMonth = !d.isBefore(first) && !d.isAfter(last)
                    Box(Modifier.weight(1f)) {
                        if (inMonth) DayCell(data(d), s, selected = d == anchor, today = d == today) { onSelect(d) }
                        else Spacer(Modifier.fillMaxWidth().aspectRatio(0.78f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: DayData, s: AppSettings, selected: Boolean, today: Boolean, onClick: () -> Unit) {
    val x = LocalExtra.current
    val j = day.jewish
    val visible = JewishUi.visible(j, s).filter { it.category != HolidayCategory.SPECIAL_SHABBAT }
    val festive = j.isRestDay
    val h = j.hebrew
    val primary: String
    val secondary: String?
    when (s.calendarMode) {
        CalendarMode.GREGORIAN -> { primary = day.date.dayOfMonth.toString(); secondary = null }
        CalendarMode.HEBREW -> { primary = HebrewFormat.numberPlain(h.day); secondary = null }
        CalendarMode.COMBINED -> { primary = day.date.dayOfMonth.toString(); secondary = HebrewFormat.numberPlain(h.day) }
    }
    val bg = when {
        selected -> MaterialTheme.colorScheme.primary
        festive -> x.shabbat.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.fillMaxWidth().aspectRatio(0.78f).clip(RoundedCornerShape(12.dp)).background(bg)
            .then(if (today && !selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(onClick = onClick).padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(primary, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp), color = fg, fontWeight = if (today) FontWeight.Bold else FontWeight.Medium)
        if (secondary != null) Text(secondary, style = MaterialTheme.typography.labelSmall, color = if (selected) fg.copy(alpha = 0.8f) else MaterialTheme.colorScheme.secondary)
        visible.firstOrNull()?.let {
            Text(it.title.substringBefore(" – "), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                color = if (selected) fg else JewishUi.color(it.category), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.weight(1f))
        val dots = day.events.size + day.external.size + day.tasks.count { !it.done } + day.personal.size
        if (dots > 0) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(minOf(dots, 3)) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (selected) fg else MaterialTheme.colorScheme.tertiary))
            }
        }
    }
}

@Composable
private fun DayDetails(
    day: DayData, s: AppSettings, zone: ZoneId,
    onEdit: (EventEntity) -> Unit, onToggle: (TaskEntity) -> Unit, onNew: () -> Unit, compact: Boolean = false,
) {
    val x = LocalExtra.current
    val j = day.jewish
    val zm = remember(day.date, s) { ZmanimEngine(s.zmanim).day(s.place, day.date, j) }
    LifeCard {
        if (!compact) {
            Text(primaryLong(day.date, s), style = MaterialTheme.typography.titleMedium)
            secondaryLong(day.date, s)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary) }
        }
        val jewishEvents = JewishUi.visible(j, s)
        if (jewishEvents.isNotEmpty() || j.parsha != null || j.omer != null) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                jewishEvents.forEach { Pill(it.title, JewishUi.color(it.category)) }
                if (s.showParsha) j.parsha?.let { Pill("פרשת $it", x.shabbat) }
                if (s.showOmer) j.omer?.let { Pill("היום $it לעומר", x.gold) }
            }
        }
        zm[ZmanKey.CANDLE_LIGHTING]?.let { z -> z.displayTime(s.place.zone)?.let { Text("${z.label}: ${ltr(Fmt.time(it.toInstant(), s.place.zone))} · ${s.place.name}", style = MaterialTheme.typography.bodyMedium, color = x.shabbat) } }
        zm[ZmanKey.HAVDALAH]?.let { z -> z.displayTime(s.place.zone)?.let { Text("${z.label}: ${ltr(Fmt.time(it.toInstant(), s.place.zone))}", style = MaterialTheme.typography.bodyMedium, color = x.shabbat) } }
        zm[ZmanKey.FAST_ENDS]?.let { z -> z.displayTime(s.place.zone)?.let { Text("${z.label}: ${ltr(Fmt.time(it.toInstant(), s.place.zone))}", style = MaterialTheme.typography.bodyMedium, color = x.fast) } }
        day.personal.forEach { (p, n) -> Text(JewishUi.personalLabel(p, n), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary) }

        val blocks = day.events.filter { !it.allDay }.map { TimeBlock("e${it.id}", it.title, it.startMillis, it.endMillis) } +
            day.external.filter { !it.allDay }.map { TimeBlock("x${it.id}", it.title, it.begin, it.end) }
        val conflicts = Conflicts.find(blocks)
        if (conflicts.isNotEmpty()) Text("התנגשות: ${conflicts.joinToString { "\"${it.a.title}\" ו\"${it.b.title}\"" }}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)

        if (day.events.isEmpty() && day.tasks.isEmpty() && day.external.isEmpty()) {
            Text("אין אירועים או משימות.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        day.events.sortedBy { it.startMillis }.forEach { e -> EventRow(e.title, timeText(e.allDay, e.startMillis, e.endMillis, zone), e.location, priorityColor(e.priority), place = e.location) { onEdit(e) } }
        day.external.forEach { e -> EventRow(e.title, timeText(e.allDay, e.begin, e.end, zone), listOf(e.calendar, e.location).filter { it.isNotBlank() }.joinToString(" · "), Color(e.color), place = e.location) {} }
        day.tasks.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = t.done, onCheckedChange = { onToggle(t) })
                Text(t.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                    color = if (t.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                t.dueMinutes?.let { Text(ltr(Fmt.minutesOfDay(it)), style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (!compact) TextButton(onClick = onNew) { Text("+ אירוע ביום הזה") }
    }
}

@Composable
private fun priorityColor(p: Priority) = when (p) {
    Priority.HIGH -> MaterialTheme.colorScheme.error
    Priority.NORMAL -> MaterialTheme.colorScheme.primary
    Priority.LOW -> MaterialTheme.colorScheme.outline
}

private fun timeText(allDay: Boolean, start: Long, end: Long, zone: ZoneId) =
    if (allDay) "כל היום" else ltr("${Fmt.time(start, zone)}–${Fmt.time(end, zone)}")

@Composable
private fun EventRow(title: String, time: String, sub: String, color: Color, place: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(4.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(time, sub).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (place.isNotBlank()) {
            val context = androidx.compose.ui.platform.LocalContext.current
            androidx.compose.material3.IconButton(onClick = { app.lifeos.integrations.Apps.navigate(context, place) }) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.LocationOn, contentDescription = "ניווט ל$place", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun WeekRow(day: DayData, s: AppSettings, zone: ZoneId, selected: Boolean, onClick: () -> Unit) {
    val x = LocalExtra.current
    val j = day.jewish
    LifeCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("יום ${Fmt.dayName(day.date.dayOfWeek)} · ${dateLabel(day.date, s, short = true)}", style = MaterialTheme.typography.titleSmall,
                    color = if (j.isRestDay) x.shabbat else if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            if (day.date == LocalDate.now()) Pill("היום", MaterialTheme.colorScheme.secondary)
        }
        val labels = JewishUi.visible(j, s).map { it.title } + listOfNotNull(j.parsha?.takeIf { s.showParsha }?.let { "פרשת $it" }) +
            day.personal.map { (p, n) -> JewishUi.personalLabel(p, n) }
        if (labels.isNotEmpty()) Text(labels.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = x.holiday)
        day.events.sortedBy { it.startMillis }.forEach { Text("${timeText(it.allDay, it.startMillis, it.endMillis, zone)}  ${it.title}", style = MaterialTheme.typography.bodyMedium) }
        day.external.forEach { Text("${timeText(it.allDay, it.begin, it.end, zone)}  ${it.title}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        day.tasks.filter { !it.done }.forEach { Text("☐ ${it.title}", style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Hour grid for one day. Long-press an event and drag it to move it (15-minute steps). */
@Composable
private fun Timeline(day: DayData, zone: ZoneId, onEdit: (EventEntity) -> Unit, onMove: (EventEntity, Long) -> Unit) {
    val hourHeight = 56.dp
    val density = LocalDensity.current
    val pxPerMinute = with(density) { hourHeight.toPx() } / 60f
    val dayStart = day.date.atStartOfDay(zone).toInstant().toEpochMilli()
    val timed = day.events.filter { !it.allDay }.sortedBy { it.startMillis }
    // Side-by-side columns for overlapping events.
    val columns = HashMap<Long, Int>()
    val ends = ArrayList<Long>()
    for (e in timed) {
        val col = ends.indexOfFirst { it <= e.startMillis }.let { if (it == -1) { ends += e.endMillis; ends.size - 1 } else { ends[it] = e.endMillis; it } }
        columns[e.id] = col
    }
    val colCount = maxOf(1, ends.size)
    Text("לחיצה ארוכה על אירוע וגרירה מזיזה אותו", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(hourHeight * 24)) {
            val gutter = 44.dp
            val laneWidth = (maxWidth - gutter) / colCount
            (0..23).forEach { h ->
                Row(Modifier.offset(y = hourHeight * h).fillMaxWidth()) {
                    Text(ltr("%02d:00".format(h)), Modifier.width(gutter), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider(Modifier.padding(top = 7.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            timed.forEach { e ->
                var drag by remember(e.id, e.startMillis) { mutableFloatStateOf(0f) }
                val startMin = ((maxOf(e.startMillis, dayStart) - dayStart) / 60_000f)
                val durMin = ((minOf(e.endMillis, dayStart + 86_400_000) - maxOf(e.startMillis, dayStart)) / 60_000f).coerceAtLeast(20f)
                val col = columns[e.id] ?: 0
                Box(
                    Modifier
                        .offset { IntOffset((with(density) { (gutter + laneWidth * col).toPx() }).roundToInt(), (startMin * pxPerMinute + drag).roundToInt()) }
                        .width(laneWidth - 4.dp).height(with(density) { (durMin * pxPerMinute).toDp() })
                        .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                        .pointerInput(e.id, e.startMillis) {
                            detectDragGesturesAfterLongPress(
                                onDrag = { change, amount -> change.consume(); drag += amount.y },
                                onDragEnd = {
                                    val minutes = ((drag / pxPerMinute) / 15f).roundToInt() * 15L
                                    drag = 0f
                                    onMove(e, minutes)
                                },
                                onDragCancel = { drag = 0f },
                            )
                        }
                        .clickable { onEdit(e) }.padding(6.dp),
                ) {
                    Column {
                        Text(e.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(timeText(false, e.startMillis, e.endMillis, zone), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            day.tasks.filter { it.dueMinutes != null && !it.done }.forEach { t ->
                Row(Modifier.offset(x = gutter, y = with(density) { (t.dueMinutes!! * pxPerMinute).toDp() }), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
                    Text(" ${t.title}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }
    }
}

@Composable
private fun EventEditor(
    initial: EventEntity, all: List<EventEntity>, zone: ZoneId,
    onDismiss: () -> Unit, onSave: (EventEntity) -> Unit, onDelete: (() -> Unit)?,
) {
    val startZ = java.time.Instant.ofEpochMilli(initial.startMillis).atZone(zone)
    val endZ = java.time.Instant.ofEpochMilli(initial.endMillis).atZone(zone)
    var title by remember { mutableStateOf(initial.title) }
    var allDay by remember { mutableStateOf(initial.allDay) }
    var date by remember { mutableStateOf(startZ.toLocalDate()) }
    var start by remember { mutableStateOf(startZ.toLocalTime()) }
    var end by remember { mutableStateOf(endZ.toLocalTime()) }
    var endDate by remember { mutableStateOf(endZ.toLocalDate()) }
    var location by remember { mutableStateOf(initial.location) }
    var notes by remember { mutableStateOf(initial.notes) }
    var priority by remember { mutableStateOf(initial.priority) }
    var reminder by remember { mutableStateOf(initial.reminderMinutes) }
    var area by remember { mutableStateOf(initial.area) }

    fun build(): EventEntity {
        val s = if (allDay) date.atStartOfDay(zone) else date.atTime(start).atZone(zone)
        var e = if (allDay) endDate.coerceAtLeast(date).plusDays(1).atStartOfDay(zone) else endDate.atTime(end).atZone(zone)
        if (!e.isAfter(s)) e = s.plusHours(1)
        return initial.copy(
            title = title.trim(), allDay = allDay, startMillis = s.toInstant().toEpochMilli(), endMillis = e.toInstant().toEpochMilli(),
            location = location.trim(), notes = notes.trim(), priority = priority, reminderMinutes = reminder, area = area,
        )
    }
    val draft = build()
    val clashes = if (draft.allDay) emptyList() else all.filter {
        it.id != draft.id && !it.allDay && it.startMillis < draft.endMillis && it.endMillis > draft.startMillis
    }
    FormSheet(
        title = if (initial.id == 0L) "אירוע חדש" else "עריכת אירוע",
        onDismiss = onDismiss, onSave = { onSave(build()) }, saveEnabled = title.isNotBlank(), onDelete = onDelete,
    ) {
        app.lifeos.ui.Field(title, { title = it }, "שם האירוע")
        app.lifeos.ui.SwitchRow("כל היום", allDay, { allDay = it })
        app.lifeos.ui.DateField("תאריך", date, { d -> d?.let { val diff = java.time.temporal.ChronoUnit.DAYS.between(date, it); date = it; endDate = endDate.plusDays(diff) } }, clearable = false)
        if (!allDay) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                app.lifeos.ui.TimeField("התחלה", start, { t ->
                    t?.let {
                        val len = java.time.Duration.between(date.atTime(start), endDate.atTime(end))
                        start = it
                        val ne = date.atTime(it).plus(len)
                        endDate = ne.toLocalDate(); end = ne.toLocalTime()
                    }
                }, Modifier.weight(1f), clearable = false)
                app.lifeos.ui.TimeField("סיום", end, { t -> t?.let { end = it } }, Modifier.weight(1f), clearable = false)
            }
            if (endDate != date) Text("מסתיים ב־${Fmt.dayMonth(endDate)}", style = MaterialTheme.typography.bodySmall)
        } else {
            app.lifeos.ui.DateField("עד תאריך", endDate, { d -> d?.let { endDate = it.coerceAtLeast(date) } }, clearable = false)
        }
        if (clashes.isNotEmpty()) {
            Text("שימו לב: חופף ל־${clashes.joinToString { "\"${it.title}\" (${Fmt.time(it.startMillis, zone)})" }}",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        app.lifeos.ui.Field(location, { location = it }, "מקום")
        app.lifeos.ui.Field(notes, { notes = it }, "הערות", singleLine = false, minLines = 2)
        Text("עדיפות", style = MaterialTheme.typography.labelLarge)
        Segmented(Priority.entries, priority, { it.label }, { priority = it })
        Text("תזכורת", style = MaterialTheme.typography.labelLarge)
        app.lifeos.ui.ChipChoice(listOf<Int?>(null, 0, 10, 30, 60, 1440), reminder, { app.lifeos.ui.reminderLabel(it) }, { reminder = it })
        Text("תחום", style = MaterialTheme.typography.labelLarge)
        Segmented(app.lifeos.data.Area.entries, area, { it.label }, { area = it })
    }
}
