package app.lifeos.documents

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.lifeos.data.DocumentEntity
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
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.write
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.UUID

val DOC_CATEGORIES = listOf("קבלה", "חשבונית", "אחריות", "חוזה", "ביטוח", "רפואי", "רכב", "תעודה", "אחר")

object DocumentFiles {
    fun dir(context: Context) = File(context.filesDir, "documents").apply { mkdirs() }
    fun file(context: Context, d: DocumentEntity) = File(dir(context), d.fileName)

    /** Copies a picked file into private storage. Returns (fileName, mime, size, displayName). */
    suspend fun import(context: Context, uri: Uri): Triple<String, String, Pair<Long, String>>? = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        val mime = cr.getType(uri) ?: "application/octet-stream"
        var display = "מסמך"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0)?.let { display = it } }
        val ext = display.substringAfterLast('.', "").take(8).filter { it.isLetterOrDigit() }
        val name = UUID.randomUUID().toString() + if (ext.isNotEmpty()) ".$ext" else ""
        val target = File(dir(context), name)
        val ok = runCatching { cr.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } }.getOrNull() != null
        if (!ok) { target.delete(); return@withContext null }
        Triple(name, mime, target.length() to display.substringBeforeLast('.'))
    }

    fun uri(context: Context, d: DocumentEntity): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", file(context, d))
}

@Composable
fun DocumentsScreen(back: () -> Unit) {
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val docs by collect(initial = emptyList<DocumentEntity>()) { db.documents().all() }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<DocumentEntity?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val today = LocalDate.now().toEpochDay()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val r = DocumentFiles.import(context, uri)
            if (r == null) error = "לא הצלחנו להעתיק את הקובץ."
            else editing = DocumentEntity(title = r.third.second, category = "אחר", fileName = r.first, mime = r.second, sizeBytes = r.third.first)
        }
    }

    ScreenScaffold("מסמכים", onBack = back, fab = {
        ExtendedFloatingActionButton(onClick = { picker.launch(arrayOf("application/pdf", "image/*", "*/*")) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("הוספת מסמך") })
    }) { pad ->
        ScrollColumn(pad) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("חיפוש") }, singleLine = true, shape = MaterialTheme.shapes.small)
            ChipChoice(listOf<String?>(null) + DOC_CATEGORIES.filter { cat -> docs.any { it.category == cat } }, category, { it ?: "הכול" }, { category = it })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            val shown = docs.filter { d ->
                (category == null || d.category == category) &&
                    (query.isBlank() || d.title.contains(query, true) || d.notes.contains(query, true) || d.category.contains(query, true))
            }
            if (docs.isEmpty()) EmptyState("אין מסמכים", "קבלות, חשבוניות, תעודות אחריות וחוזים. הקבצים נשמרים רק בטלפון, ואפשר לקבל תזכורת לפני שהתוקף פג.")
            else if (shown.isEmpty()) Text("לא נמצאו מסמכים.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            shown.forEach { d ->
                LifeCard(onClick = { open(context, d) { error = it } }, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(when { d.mime.startsWith("image/") -> Icons.Default.Image; d.mime == "application/pdf" -> Icons.Default.PictureAsPdf; else -> Icons.Default.Description },
                            null, tint = MaterialTheme.colorScheme.secondary)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(d.title, style = MaterialTheme.typography.titleSmall)
                            Text(listOfNotNull(d.category, size(d.sizeBytes), d.expiryDate?.let { "בתוקף עד " + Fmt.short(LocalDate.ofEpochDay(it)) }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        d.expiryDate?.let { e ->
                            when {
                                e < today -> Pill("פג תוקף", MaterialTheme.colorScheme.error)
                                e <= today + 30 -> Pill("פג בקרוב", MaterialTheme.colorScheme.tertiary)
                                else -> {}
                            }
                        }
                        IconButton(onClick = { share(context, d) }) { Icon(Icons.Default.Share, "שיתוף") }
                        IconButton(onClick = { editing = d }) { Icon(Icons.Default.Description, "פרטים") }
                    }
                }
            }
        }
    }
    editing?.let { d ->
        var title by remember(d.fileName) { mutableStateOf(d.title) }
        var cat by remember(d.fileName) { mutableStateOf(d.category) }
        var expiry by remember(d.fileName) { mutableStateOf(d.expiryDate?.let(LocalDate::ofEpochDay)) }
        var notes by remember(d.fileName) { mutableStateOf(d.notes) }
        val isNew = d.id == 0L
        FormSheet(if (isNew) "מסמך חדש" else "פרטי מסמך", saveEnabled = title.isNotBlank(),
            onDismiss = { if (isNew) DocumentFiles.file(context, d).delete(); editing = null },
            onDelete = if (!isNew) ({ c.write { db.documents().delete(d); DocumentFiles.file(context, d).delete() }; editing = null }) else null,
            onSave = {
                val v = d.copy(title = title.trim(), category = cat, expiryDate = expiry?.toEpochDay(), notes = notes.trim())
                c.write { if (isNew) db.documents().insert(v) else db.documents().update(v) }; editing = null
            }) {
            Field(title, { title = it }, "שם המסמך")
            ChipChoice(DOC_CATEGORIES, cat, { it }, { cat = it })
            DateField("תוקף עד (רשות)", expiry, { expiry = it })
            if (expiry != null) Text("תזכורת 30 יום ו־7 ימים לפני, וביום עצמו.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Field(notes, { notes = it }, "הערות (למשל: מספר פוליסה, איפה המקור)", singleLine = false)
        }
    }
}

private fun size(b: Long) = when {
    b >= 1_048_576 -> "%.1f MB".format(java.util.Locale.US, b / 1_048_576.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

private fun open(context: Context, d: DocumentEntity, onError: (String) -> Unit) {
    if (!DocumentFiles.file(context, d).exists()) { onError("הקובץ לא נמצא."); return }
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(DocumentFiles.uri(context, d), d.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { context.startActivity(i) } catch (_: ActivityNotFoundException) { onError("אין בטלפון אפליקציה שפותחת את סוג הקובץ הזה.") }
}

private fun share(context: Context, d: DocumentEntity) {
    if (!DocumentFiles.file(context, d).exists()) return
    val i = Intent(Intent.ACTION_SEND).setType(d.mime).putExtra(Intent.EXTRA_STREAM, DocumentFiles.uri(context, d)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(i, d.title))
}
