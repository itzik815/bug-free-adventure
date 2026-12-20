package app.lifeos.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lifeos.data.ReminderEntity
import app.lifeos.data.ReminderKind
import app.lifeos.data.Repeat
import app.lifeos.domain.Recurrence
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
import app.lifeos.ui.TimeField
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.label
import app.lifeos.ui.ltr
import app.lifeos.ui.write
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun RemindersScreen(back: () -> Unit) {
    val c = container()
    val list by collect(initial = emptyList<ReminderEntity>()) { db.reminders().all() }
    var editing by remember { mutableStateOf<ReminderEntity?>(null) }
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()

    ScreenScaffold("תזכורות", onBack = back, fab = {
        ExtendedFloatingActionButton(onClick = {
            editing = ReminderEntity(title = "", atMillis = LocalDate.now().atTime(LocalTime.now().plusHours(1).withMinute(0)).atZone(zone).toInstant().toEpochMilli())
        }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("תזכורת") })
    }) { pad ->
        ScrollColumn(pad) {
            Text("כאן התזכורות הכלליות. תזכורות של משימות, אירועים, תשלומים קבועים, מסמכים וזמני שבת וחג נקבעות מהמסכים שלהן ומההגדרות.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (list.isEmpty()) EmptyState("אין תזכורות", "תזכורת חד־פעמית או חוזרת: כל יום, כל שבוע, כל חודש או כל שנה.")
            val (upcoming, past) = list.partition { it.active && (it.repeat != Repeat.NONE || it.atMillis > now) }
            if (upcoming.isNotEmpty()) SectionTitle("פעילות")
            upcoming.sortedBy { Recurrence.nextFire(it.atMillis, it.repeat, now, zone) ?: Long.MAX_VALUE }.forEach { r ->
                Row0(r, Recurrence.nextFire(r.atMillis, r.repeat, now, zone), zone, onClick = { editing = r }) { on -> c.write { db.reminders().update(r.copy(active = on)) } }
            }
            if (past.isNotEmpty()) SectionTitle("עברו או כבויות")
            past.forEach { r -> Row0(r, null, zone, onClick = { editing = r }) { on -> c.write { db.reminders().update(r.copy(active = on)) } } }
        }
    }
    editing?.let { r ->
        ReminderEditor(r, zone, onDismiss = { editing = null }, onDelete = if (r.id != 0L) ({ c.write { db.reminders().delete(r) }; editing = null }) else null) { v ->
            c.write { if (v.id == 0L) db.reminders().insert(v) else db.reminders().update(v) }; editing = null
        }
    }
}

@Composable
private fun Row0(r: ReminderEntity, next: Long?, zone: ZoneId, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    LifeCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.title, style = MaterialTheme.typography.titleSmall)
                val at = Instant.ofEpochMilli(next ?: r.atMillis).atZone(zone)
                Text(listOfNotNull(Fmt.relative(at.toLocalDate()) + " " + ltr(Fmt.time(at.toLocalTime())), r.repeat.takeIf { it != Repeat.NONE }?.label,
                    r.kind.takeIf { it != ReminderKind.GENERAL }?.label).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = r.active, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun ReminderEditor(initial: ReminderEntity, zone: ZoneId, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (ReminderEntity) -> Unit) {
    val at = Instant.ofEpochMilli(initial.atMillis).atZone(zone)
    var title by remember { mutableStateOf(initial.title) }
    var note by remember { mutableStateOf(initial.note) }
    var date by remember { mutableStateOf(at.toLocalDate()) }
    var time by remember { mutableStateOf(at.toLocalTime().withSecond(0).withNano(0)) }
    var repeat by remember { mutableStateOf(initial.repeat) }
    var kind by remember { mutableStateOf(initial.kind) }
    val millis = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    val inPast = repeat == Repeat.NONE && millis <= System.currentTimeMillis()
    FormSheet(if (initial.id == 0L) "תזכורת חדשה" else "עריכת תזכורת", onDismiss = onDismiss, onDelete = onDelete, saveEnabled = title.isNotBlank(),
        onSave = { onSave(initial.copy(title = title.trim(), note = note.trim(), atMillis = millis, repeat = repeat, kind = kind, active = true)) }) {
        Field(title, { title = it }, "על מה להזכיר?")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DateField("תאריך", date, { d -> d?.let { date = it } }, Modifier.weight(1f), clearable = false)
            TimeField("שעה", time, { t -> t?.let { time = it } }, Modifier.weight(1f), clearable = false)
        }
        if (inPast) Text("המועד כבר עבר. בחרו מועד עתידי או חזרה.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Text("חזרה", style = MaterialTheme.typography.labelLarge)
        ChipChoice(Repeat.entries, repeat, { it.label }, { repeat = it })
        Text("סוג", style = MaterialTheme.typography.labelLarge)
        ChipChoice(ReminderKind.entries, kind, { it.label }, { kind = it })
        Field(note, { note = it }, "פירוט (רשות)", singleLine = false)
    }
}
