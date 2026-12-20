package app.lifeos.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.lifeos.data.Area
import app.lifeos.data.GoalEntity
import app.lifeos.data.Priority
import app.lifeos.data.TaskEntity
import app.lifeos.ui.ChipChoice
import app.lifeos.ui.DateField
import app.lifeos.ui.EmptyState
import app.lifeos.ui.Field
import app.lifeos.ui.Fmt
import app.lifeos.ui.FormSheet
import app.lifeos.ui.LifeCard
import app.lifeos.ui.Pill
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Segmented
import app.lifeos.ui.TimeField
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.label
import app.lifeos.ui.ltr
import app.lifeos.ui.write
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private enum class Filter(val label: String) { OPEN("פתוחות"), TODAY("היום"), LATE("באיחור"), DONE("הושלמו") }

@Composable
fun TasksScreen() {
    val c = container()
    val tasks by collect(initial = emptyList<TaskEntity>()) { db.tasks().all() }
    val goals by collect(initial = emptyList<GoalEntity>()) { db.goals().all() }
    var filter by rememberSaveable { mutableStateOf(Filter.OPEN) }
    var area by rememberSaveable { mutableStateOf<Area?>(null) }
    var editing by remember { mutableStateOf<TaskEntity?>(null) }
    val today = LocalDate.now().toEpochDay()

    val shown = tasks.filter { t ->
        (area == null || t.area == area) && when (filter) {
            Filter.OPEN -> !t.done
            Filter.TODAY -> !t.done && t.dueDate != null && t.dueDate <= today
            Filter.LATE -> !t.done && t.dueDate != null && t.dueDate < today
            Filter.DONE -> t.done
        }
    }.let { if (filter == Filter.DONE) it.sortedByDescending { t -> t.doneAt ?: 0 } else it }

    ScreenScaffold("משימות", fab = {
        ExtendedFloatingActionButton(onClick = { editing = TaskEntity(title = "", dueDate = today) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("משימה") })
    }) { pad ->
        ScrollColumn(pad) {
            Segmented(Filter.entries, filter, { f ->
                val n = when (f) {
                    Filter.OPEN -> tasks.count { !it.done }
                    Filter.TODAY -> tasks.count { !it.done && it.dueDate != null && it.dueDate <= today }
                    Filter.LATE -> tasks.count { !it.done && it.dueDate != null && it.dueDate < today }
                    Filter.DONE -> -1
                }
                if (n > 0) "${f.label} ($n)" else f.label
            }, { filter = it })
            ChipChoice(listOf<Area?>(null, Area.PERSONAL, Area.BUSINESS), area, { it?.label ?: "הכול" }, { area = it })
            if (shown.isEmpty()) EmptyState(
                when (filter) { Filter.DONE -> "עוד לא סיימת משימות"; Filter.LATE -> "אין משימות באיחור"; else -> "אין משימות" },
                if (filter == Filter.OPEN || filter == Filter.TODAY) "מוסיפים משימה בכפתור למטה, או מבקשים מהעוזר: ״תוסיף משימה להתקשר לרואה חשבון מחר״." else "",
            )
            // Group open tasks by when they are due.
            val groups = if (filter == Filter.DONE) listOf("" to shown) else shown.groupBy { t ->
                when {
                    t.dueDate == null -> "בלי תאריך"
                    t.dueDate < today -> "באיחור"
                    t.dueDate == today -> "היום"
                    t.dueDate == today + 1 -> "מחר"
                    t.dueDate <= today + 7 -> "השבוע"
                    else -> "בהמשך"
                }
            }.toList().sortedBy { listOf("באיחור", "היום", "מחר", "השבוע", "בהמשך", "בלי תאריך").indexOf(it.first) }
            groups.forEach { (title, list) ->
                if (title.isNotEmpty()) SectionTitle(title)
                LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp, horizontal = 8.dp)) {
                    list.forEach { t -> TaskRow(t, goals, today, onToggle = { c.write { db.tasks().update(toggle(t)) } }, onClick = { editing = t }) }
                }
            }
        }
    }
    editing?.let { t ->
        TaskEditor(t, goals, onDismiss = { editing = null },
            onSave = { e -> c.write { if (e.id == 0L) db.tasks().insert(e) else db.tasks().update(e) }; editing = null },
            onDelete = if (t.id != 0L) ({ c.write { db.tasks().delete(t) }; editing = null }) else null)
    }
}

fun toggle(t: TaskEntity) = t.copy(done = !t.done, doneAt = if (t.done) null else System.currentTimeMillis())

@Composable
private fun TaskRow(t: TaskEntity, goals: List<GoalEntity>, today: Long, onToggle: () -> Unit, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Checkbox(checked = t.done, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 6.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)) {
            Text(t.title, style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (t.done) TextDecoration.LineThrough else null,
                color = if (t.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,)
            val meta = listOfNotNull(
                t.dueDate?.let { Fmt.relative(LocalDate.ofEpochDay(it)) + (t.dueMinutes?.let { m -> " " + ltr(Fmt.minutesOfDay(m)) } ?: "") },
                t.area.takeIf { it == Area.BUSINESS }?.label,
                goals.firstOrNull { it.id == t.goalId }?.let { "יעד: ${it.title}" },
                if (t.remindAt != null && !t.done) "🔔" else null,
            )
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = if (!t.done && t.dueDate != null && t.dueDate < today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (t.priority == Priority.HIGH && !t.done) Pill("דחוף", MaterialTheme.colorScheme.error)
    }
}


@Composable
private fun TaskEditor(initial: TaskEntity, goals: List<GoalEntity>, onDismiss: () -> Unit, onSave: (TaskEntity) -> Unit, onDelete: (() -> Unit)?) {
    val zone = ZoneId.systemDefault()
    var title by remember { mutableStateOf(initial.title) }
    var notes by remember { mutableStateOf(initial.notes) }
    var date by remember { mutableStateOf(initial.dueDate?.let(LocalDate::ofEpochDay)) }
    var time by remember { mutableStateOf(initial.dueMinutes?.let { LocalTime.of(it / 60, it % 60) }) }
    var priority by remember { mutableStateOf(initial.priority) }
    var area by remember { mutableStateOf(initial.area) }
    var goalId by remember { mutableStateOf(initial.goalId) }
    // Reminder offset in minutes before the due moment; recovered from the stored moment when possible.
    val dueMoment = { d: LocalDate?, t: LocalTime? -> d?.atTime(t ?: LocalTime.of(9, 0))?.atZone(zone)?.toInstant()?.toEpochMilli() }
    var remind by remember {
        mutableStateOf(initial.remindAt?.let { r -> dueMoment(date, time)?.let { ((it - r) / 60_000).toInt() } ?: 0 })
    }
    FormSheet(if (initial.id == 0L) "משימה חדשה" else "עריכת משימה", onDismiss = onDismiss, saveEnabled = title.isNotBlank(), onDelete = onDelete, onSave = {
        val due = dueMoment(date, time)
        onSave(initial.copy(
            title = title.trim(), notes = notes.trim(), dueDate = date?.toEpochDay(), dueMinutes = time?.let { it.hour * 60 + it.minute },
            priority = priority, area = area, goalId = goalId,
            remindAt = if (remind != null && due != null) due - remind!! * 60_000L else null,
        ))
    }) {
        Field(title, { title = it }, "מה צריך לעשות?")
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            DateField("תאריך יעד", date, { date = it }, Modifier.weight(1f))
            TimeField("שעה", time, { time = it }, Modifier.weight(1f))
        }
        Text("עדיפות", style = MaterialTheme.typography.labelLarge)
        Segmented(Priority.entries, priority, { it.label }, { priority = it })
        Text("תחום", style = MaterialTheme.typography.labelLarge)
        Segmented(Area.entries, area, { it.label }, { area = it })
        if (date != null) {
            Text("תזכורת" + if (time == null) " (לפי 09:00)" else "", style = MaterialTheme.typography.labelLarge)
            ChipChoice(listOf<Int?>(null, 0, 30, 60, 1440), remind, { app.lifeos.ui.reminderLabel(it) }, { remind = it })
        }
        if (goals.isNotEmpty()) {
            Text("שייכת ליעד", style = MaterialTheme.typography.labelLarge)
            ChipChoice(listOf<Long?>(null) + goals.map { it.id }, goalId, { id -> goals.firstOrNull { it.id == id }?.title ?: "בלי" }, { goalId = it })
        }
        Field(notes, { notes = it }, "הערות", singleLine = false, minLines = 2)
    }
}
