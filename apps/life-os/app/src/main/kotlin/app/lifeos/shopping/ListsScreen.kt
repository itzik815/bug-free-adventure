package app.lifeos.shopping

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.lifeos.data.ListEntity
import app.lifeos.data.ListItemEntity
import app.lifeos.data.ListKind
import app.lifeos.data.TaskEntity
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
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.label
import app.lifeos.ui.write
import java.time.LocalDate

private val SHOP_CATEGORIES = listOf("ירקות ופירות", "מוצרי חלב", "מאפים", "בשר ודגים", "יבשים", "ניקיון", "פארם", "אחר")

@Composable
fun ListsScreen(back: () -> Unit) {
    val c = container()
    val lists by collect(initial = emptyList<ListEntity>()) { db.lists().lists() }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    val selected = lists.firstOrNull { it.id == selectedId } ?: lists.firstOrNull()
    val items by collect(selected?.id, initial = emptyList<ListItemEntity>()) { db.lists().items(selected?.id ?: -1) }
    var newList by remember { mutableStateOf(false) }
    var editItem by remember { mutableStateOf<ListItemEntity?>(null) }
    var text by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) { if (message != null) { kotlinx.coroutines.delay(2500); message = null } }

    ScreenScaffold("קניות וסידורים", onBack = back, actions = {
        IconButton(onClick = { newList = true }) { Icon(Icons.Default.Add, contentDescription = "רשימה חדשה") }
    }) { pad ->
        ScrollColumn(pad) {
            if (lists.isEmpty()) {
                EmptyState("אין רשימות", "רשימת קניות לסופר או רשימת סידורים. כל פריט אפשר להפוך למשימה עם תאריך.", "יצירת רשימות קניות וסידורים") {
                    c.write { db.lists().insertList(ListEntity(name = "קניות", kind = ListKind.SHOPPING)); db.lists().insertList(ListEntity(name = "סידורים", kind = ListKind.ERRANDS)) }
                }
                return@ScrollColumn
            }
            ChipChoice(lists, selected, { it.name }, { selectedId = it.id })
            if (selected == null) return@ScrollColumn
            OutlinedTextField(
                value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(if (selected.kind == ListKind.SHOPPING) "מה לקנות?" else "איזה סידור?") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add(c, selected, text); text = "" }),
                trailingIcon = { IconButton(onClick = { add(c, selected, text); text = "" }, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "הוספה") } },
                shape = MaterialTheme.shapes.small,
            )
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
            val (open, done) = items.partition { !it.done }
            if (items.isEmpty()) Text("הרשימה ריקה.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            open.groupBy { it.category }.toSortedMap(compareBy { if (it.isBlank()) "תתת" else it }).forEach { (cat, l) ->
                if (cat.isNotBlank()) SectionTitle(cat)
                LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                    l.forEach { i ->
                        ItemRow(i, onToggle = { c.write { db.lists().updateItem(i.copy(done = !i.done)) } }, onClick = { editItem = i },
                            onTask = {
                                c.write { db.tasks().insert(TaskEntity(title = (if (selected.kind == ListKind.SHOPPING) "לקנות: " else "") + i.title + (if (i.quantity.isNotBlank()) " (${i.quantity})" else ""), dueDate = i.dueDate ?: LocalDate.now().toEpochDay())) }
                                message = "נוספה משימה: ${i.title}"
                            })
                    }
                }
            }
            if (done.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("בוצע (${done.size})", Modifier.weight(1f))
                    TextButton(onClick = { c.write { db.lists().clearDone(selected.id) } }) { Text("ניקוי") }
                }
                LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                    done.forEach { i -> ItemRow(i, onToggle = { c.write { db.lists().updateItem(i.copy(done = false)) } }, onClick = { editItem = i }, onTask = null) }
                }
            }
            OutlinedButton(onClick = { c.write { db.lists().deleteList(selected) }; selectedId = null }, modifier = Modifier.padding(top = 12.dp)) {
                Text("מחיקת הרשימה ״${selected.name}״", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (newList) {
        var name by remember { mutableStateOf("") }
        var kind by remember { mutableStateOf(ListKind.SHOPPING) }
        FormSheet("רשימה חדשה", onDismiss = { newList = false }, saveEnabled = name.isNotBlank(), onSave = {
            c.write { db.lists().insertList(ListEntity(name = name.trim(), kind = kind)) }; newList = false
        }) {
            Field(name, { name = it }, "שם הרשימה")
            Segmented(ListKind.entries, kind, { it.label }, { kind = it })
        }
    }
    editItem?.let { i ->
        var title by remember(i.id) { mutableStateOf(i.title) }
        var qty by remember(i.id) { mutableStateOf(i.quantity) }
        var cat by remember(i.id) { mutableStateOf(i.category) }
        var due by remember(i.id) { mutableStateOf(i.dueDate?.let(LocalDate::ofEpochDay)) }
        FormSheet("עריכת פריט", onDismiss = { editItem = null }, saveEnabled = title.isNotBlank(),
            onDelete = { c.write { db.lists().deleteItem(i) }; editItem = null },
            onSave = { c.write { db.lists().updateItem(i.copy(title = title.trim(), quantity = qty.trim(), category = cat.trim(), dueDate = due?.toEpochDay())) }; editItem = null }) {
            Field(title, { title = it }, "פריט")
            Field(qty, { qty = it }, "כמות (רשות)")
            if (selected?.kind == ListKind.SHOPPING) ChipChoice(SHOP_CATEGORIES, cat.takeIf { it in SHOP_CATEGORIES }, { it }, { cat = it })
            DateField("עד מתי", due, { due = it })
        }
    }
}

private fun add(c: app.lifeos.AppContainer, list: ListEntity, text: String) {
    val t = text.trim()
    if (t.isEmpty()) return
    c.write { db.lists().insertItem(ListItemEntity(listId = list.id, title = t)) }
}

@Composable
private fun ItemRow(i: ListItemEntity, onToggle: () -> Unit, onClick: () -> Unit, onTask: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = i.done, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(i.title, style = MaterialTheme.typography.bodyLarge, textDecoration = if (i.done) TextDecoration.LineThrough else null,
                color = if (i.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            val meta = listOfNotNull(i.quantity.takeIf { it.isNotBlank() }, i.dueDate?.let { "עד " + Fmt.relative(LocalDate.ofEpochDay(it)) })
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onTask != null) IconButton(onClick = onTask) { Icon(Icons.Default.TaskAlt, contentDescription = "הפיכה למשימה", tint = MaterialTheme.colorScheme.secondary) }
    }
}
