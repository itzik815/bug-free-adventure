package app.lifeos.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import app.lifeos.data.GoalEntity
import app.lifeos.data.GoalType
import app.lifeos.data.TaskEntity
import app.lifeos.ui.ChipChoice
import app.lifeos.ui.DateField
import app.lifeos.ui.EmptyState
import app.lifeos.ui.Field
import app.lifeos.ui.Fmt
import app.lifeos.ui.FormSheet
import app.lifeos.ui.LifeCard
import app.lifeos.ui.LocalExtra
import app.lifeos.ui.Pill
import app.lifeos.ui.Progress
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Segmented
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.label
import app.lifeos.ui.ltr
import app.lifeos.ui.write
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Progress expected by today if the goal advanced evenly from creation to its due date. */
fun expectedProgress(g: GoalEntity, today: LocalDate = LocalDate.now()): Float? {
    val due = g.dueDate?.let(LocalDate::ofEpochDay) ?: return null
    val start = Instant.ofEpochMilli(g.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
    val total = ChronoUnit.DAYS.between(start, due).coerceAtLeast(1)
    return (ChronoUnit.DAYS.between(start, today).toFloat() / total).coerceIn(0f, 1f)
}

fun fmtAmount(v: Double, unit: String) = (if (v % 1.0 == 0.0) "%,.0f" else "%,.1f").format(java.util.Locale.US, v) + if (unit.isNotBlank()) " $unit" else ""

@Composable
fun GoalsScreen(back: () -> Unit) {
    val c = container()
    val goals by collect(initial = emptyList<GoalEntity>()) { db.goals().all() }
    val tasks by collect(initial = emptyList<TaskEntity>()) { db.tasks().all() }
    var editing by remember { mutableStateOf<GoalEntity?>(null) }
    var updating by remember { mutableStateOf<GoalEntity?>(null) }

    ScreenScaffold("יעדים", onBack = back, fab = {
        ExtendedFloatingActionButton(onClick = { editing = GoalEntity(title = "", type = GoalType.PERSONAL, target = 0.0) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("יעד") })
    }) { pad ->
        ScrollColumn(pad) {
            if (goals.isEmpty()) EmptyState("עוד אין יעדים", "יעד כספי (חיסכון של ₪20,000), עסקי (50 הזמנות בחודש) או אישי. מעדכנים התקדמות ורואים אם עומדים בקצב.")
            listOf(false to "לטווח קצר", true to "לטווח ארוך").forEach { (long, title) ->
                val list = goals.filter { it.longTerm == long }
                if (list.isNotEmpty()) SectionTitle(title)
                list.forEach { g -> GoalCard(g, tasks.filter { it.goalId == g.id }, onEdit = { editing = g }, onUpdate = { updating = g }) }
            }
        }
    }
    editing?.let { g ->
        GoalEditor(g, onDismiss = { editing = null }, onDelete = if (g.id != 0L) ({ c.write { db.goals().delete(g) }; editing = null }) else null) { v ->
            c.write { if (v.id == 0L) db.goals().insert(v) else db.goals().update(v) }; editing = null
        }
    }
    updating?.let { g ->
        var value by remember(g.id) { mutableStateOf(fmtPlain(g.current)) }
        val v = value.replace(",", "").toDoubleOrNull()
        FormSheet("עדכון התקדמות", onDismiss = { updating = null }, saveEnabled = v != null && v >= 0, onSave = {
            c.write { db.goals().update(g.copy(current = v!!)) }; updating = null
        }) {
            Text(g.title, style = MaterialTheme.typography.titleMedium)
            Field(value, { value = it }, "כמה הושג עד עכשיו" + if (g.unit.isNotBlank()) " (${g.unit})" else "", keyboard = KeyboardType.Decimal,
                supporting = "היעד: ${fmtAmount(g.target, g.unit)}")
        }
    }
}

private fun fmtPlain(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

@Composable
private fun GoalCard(g: GoalEntity, tasks: List<TaskEntity>, onEdit: () -> Unit, onUpdate: () -> Unit) {
    val x = LocalExtra.current
    val progress = if (g.target > 0) (g.current / g.target).toFloat() else 0f
    val expected = expectedProgress(g)
    val behind = expected != null && progress < 1f && progress + 0.1f < expected
    LifeCard(onClick = onEdit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(g.title, style = MaterialTheme.typography.titleMedium)
                Text(g.type.label + (g.dueDate?.let { " · עד " + Fmt.short(LocalDate.ofEpochDay(it)) } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                progress >= 1f -> Pill("הושג", x.income)
                behind -> Pill("מאחור", x.gold)
                expected != null -> Pill("בקצב", MaterialTheme.colorScheme.primary)
            }
        }
        Progress(progress, color = if (progress >= 1f) x.income else MaterialTheme.colorScheme.primary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ltr(fmtAmount(g.current, g.unit)) + " מתוך " + ltr(fmtAmount(g.target, g.unit)) + " · ${(progress * 100).toInt()}%", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onUpdate) { Text("עדכון") }
        }
        if (behind && expected != null) Text("לפי הזמן שעבר היית אמור להיות בערך ב־${(expected * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = x.gold)
        if (tasks.isNotEmpty()) {
            val done = tasks.count { it.done }
            Text("משימות: $done מתוך ${tasks.size} הושלמו", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GoalEditor(initial: GoalEntity, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (GoalEntity) -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var type by remember { mutableStateOf(initial.type) }
    var long by remember { mutableStateOf(initial.longTerm) }
    var target by remember { mutableStateOf(if (initial.target > 0) fmtPlain(initial.target) else "") }
    var current by remember { mutableStateOf(fmtPlain(initial.current)) }
    var unit by remember { mutableStateOf(initial.unit.ifBlank { if (initial.id == 0L) "₪" else "" }) }
    var due by remember { mutableStateOf(initial.dueDate?.let(LocalDate::ofEpochDay)) }
    var notes by remember { mutableStateOf(initial.notes) }
    val t = target.replace(",", "").toDoubleOrNull(); val cu = current.replace(",", "").toDoubleOrNull()
    FormSheet(if (initial.id == 0L) "יעד חדש" else "עריכת יעד", onDismiss = onDismiss, onDelete = onDelete,
        saveEnabled = title.isNotBlank() && t != null && t > 0 && cu != null && cu >= 0,
        onSave = { onSave(initial.copy(title = title.trim(), type = type, longTerm = long, target = t!!, current = cu!!, unit = unit.trim(), dueDate = due?.toEpochDay(), notes = notes.trim())) }) {
        Field(title, { title = it }, "היעד")
        Segmented(GoalType.entries, type, { it.label }, { type = it; if (it == GoalType.FINANCIAL && unit.isBlank()) unit = "₪" })
        Segmented(listOf(false, true), long, { if (it) "טווח ארוך" else "טווח קצר" }, { long = it })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(target, { target = it }, "יעד", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
            Field(current, { current = it }, "הושג", Modifier.weight(1f), keyboard = KeyboardType.Decimal)
        }
        ChipChoice(listOf("₪", "הזמנות", "לקוחות", "ק״ג", "ספרים", "פעמים"), unit.takeIf { it.isNotBlank() }, { it }, { unit = it })
        Field(unit, { unit = it }, "יחידה")
        DateField("עד תאריך", due, { due = it })
        Field(notes, { notes = it }, "הערות", singleLine = false)
    }
}
