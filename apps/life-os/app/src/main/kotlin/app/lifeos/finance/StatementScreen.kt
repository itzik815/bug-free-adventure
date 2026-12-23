package app.lifeos.finance

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.lifeos.data.TransactionEntity
import app.lifeos.data.TxKind
import app.lifeos.domain.Money
import app.lifeos.domain.StatementLine
import app.lifeos.domain.StatementResult
import app.lifeos.integrations.StatementError
import app.lifeos.integrations.StatementReader
import app.lifeos.security.ApiKeyStore
import app.lifeos.ui.Fmt
import app.lifeos.ui.LifeCard
import app.lifeos.ui.LocalExtra
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Stat
import app.lifeos.ui.SwitchRow
import app.lifeos.ui.container
import app.lifeos.ui.ltr
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** A statement shared into LIFE OS from another app ("שיתוף ← LIFE OS"), waiting in the cache folder. */
object SharedStatement {
    const val FILE_PREFIX = "shared-statement-"
    const val EXTRA = "shared_statement"
    fun files(context: android.content.Context): List<File> =
        File(context.cacheDir, "exports").listFiles { f -> f.name.startsWith(FILE_PREFIX) }.orEmpty().sortedBy { it.name }
    val pending = kotlinx.coroutines.flow.MutableStateFlow(false)
}

/** Upload a monthly bank / card statement (Excel, CSV, PDF or a photo) and see income and expenses. */
@Composable
fun StatementScreen(back: () -> Unit) {
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasKey = remember { ApiKeyStore.has(context) }
    var useClaude by remember { mutableStateOf(hasKey) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<StatementResult?>(null) }
    var saved by remember { mutableStateOf<String?>(null) }

    fun run(block: suspend (String?) -> StatementResult) = scope.launch {
        error = null; saved = null; busy = "רגע…"
        val key = if (useClaude) ApiKeyStore.load(context) else null
        result = runCatching { block(key) }.onFailure { e ->
            error = when (e) {
                is StatementError, is app.lifeos.ai.ClaudeDirect.Failure -> e.message
                is OutOfMemoryError -> "המסמך גדול מדי לזיכרון הטלפון. נסו פחות עמודים או צילום אחד."
                else -> "הקריאה נכשלה: ${e.message ?: "שגיאה"}"
            }
        }.getOrNull()
        busy = null
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) run { key -> StatementReader.readAll(context, uris, key) { busy = it } }
    }
    val photoFile = remember { File(context.cacheDir, "exports/statement-photo.jpg") }
    val photoUri = remember { photoFile.parentFile?.mkdirs(); FileProvider.getUriForFile(context, context.packageName + ".files", photoFile) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) run { key -> StatementReader.read(context, photoUri, key) { busy = it }.also { photoFile.delete() } }
    }

    LaunchedEffect(Unit) {
        if (StatementReader.interruptedLastTime(context)) error = "בפעם הקודמת הטלפון סגר את האפליקציה באמצע הקריאה (חסר זיכרון). " +
            "כדאי לנסות פחות עמודים בכל פעם, או קובץ אקסל/CSV מהבנק."
    }
    val shared by SharedStatement.pending.collectAsState()
    LaunchedEffect(shared) {
        if (shared) {
            SharedStatement.pending.value = false
            val fs = SharedStatement.files(context)
            if (fs.isNotEmpty()) run { key ->
                try { StatementReader.readAll(context, fs.map(Uri::fromFile), key) { busy = it } } finally { fs.forEach { it.delete() } }
            }
        }
    }

    ScreenScaffold("ייבוא דף חשבון", onBack = back) { pad ->
        ScrollColumn(pad) {
            LifeCard {
                Text("מה היה החודש?", style = MaterialTheme.typography.titleMedium)
                Hint("מעלים את הפירוט החודשי של הבנק או של כרטיס האשראי, ומקבלים כמה נכנס, כמה יצא ועל מה.")
                Hint("הכי מדויק: קובץ אקסל או CSV מאתר הבנק (\"ייצוא לאקסל\"). אפשר גם PDF, צילום של הדף או כמה צילומי מסך יחד.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = {
                        pick.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel",
                            "text/csv", "text/comma-separated-values", "text/plain", "text/html", "application/pdf", "image/*", "application/octet-stream"))
                    }, enabled = busy == null) { Text("בחירת קבצים") }
                    OutlinedButton(onClick = { camera.launch(photoUri) }, enabled = busy == null) { Text("צילום הדף") }
                }
                if (hasKey) SwitchRow("קריאה עם Claude (לתמונות ו־PDF)", useClaude, { useClaude = it },
                    if (useClaude) "מדויק יותר בצילומים. הקובץ נשלח ל־Anthropic, בעלות קטנה בחשבון שלך." else "קריאה חינמית בטלפון בלבד")
                else Hint("תמונות ו־PDF נקראים בטלפון עצמו, בחינם ובלי אינטרנט.")
            }
            busy?.let { msg ->
                LifeCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.padding(4.dp)); Text(msg)
                    }
                }
            }
            error?.let { LifeCard { Text(it, color = MaterialTheme.colorScheme.error) } }
            result?.let { r ->
                Results(r, onChange = { result = it; saved = null })
                Button(onClick = {
                    scope.launch {
                        val (added, skipped) = save(c, r)
                        c.changed()
                        saved = "נשמרו $added תנועות בכספים." + if (skipped > 0) " $skipped כבר היו ודולגו." else ""
                    }
                }, enabled = saved == null && r.lines.any { !it.internal }, modifier = Modifier.fillMaxWidth()) {
                    Text("שמירה בכספים (${r.lines.count { !it.internal }} תנועות)")
                }
                saved?.let { Hint(it) }
            }
        }
    }
}

private suspend fun save(c: app.lifeos.AppContainer, r: StatementResult): Pair<Int, Int> {
    val dates = r.lines.mapNotNull { it.date?.toEpochDay() }
    val fallback = (r.month?.atEndOfMonth() ?: LocalDate.now()).toEpochDay()
    val existing = c.db.finance().betweenNow((dates.minOrNull() ?: fallback) - 1, (dates.maxOrNull() ?: fallback) + 1)
        .map { Triple(it.date, it.amount, it.kind) }.toMutableList()
    var added = 0; var skipped = 0
    for (l in r.lines) {
        if (l.internal) continue // money between the user's own accounts is not income or spending
        val kind = if (l.income) TxKind.INCOME else TxKind.EXPENSE
        val day = l.date?.toEpochDay() ?: fallback
        val key = Triple(day, l.agorot, kind)
        // Same day, same amount, same direction: already in LIFE OS (an earlier import or typed by hand).
        if (existing.remove(key)) { skipped++; continue }
        c.db.finance().insert(TransactionEntity(kind = kind, amount = l.agorot, category = l.category, date = day, note = l.description.take(80)))
        added++
    }
    return added to skipped
}

@Composable
private fun Results(r: StatementResult, onChange: (StatementResult) -> Unit) {
    val x = LocalExtra.current
    val multi = r.months.size > 1
    val first = r.firstDate; val last = r.lastDate
    SectionTitle(when {
        multi && first != null && last != null -> "סיכום ${Fmt.short(first)} – ${Fmt.short(last)}"
        r.month != null -> "סיכום ${Fmt.month(r.month!!)}"
        else -> "סיכום"
    })
    LifeCard {
        Row(Modifier.fillMaxWidth()) {
            Stat("הכנסות", Money.format(r.income), Modifier.weight(1f), x.income)
            Stat("הוצאות", Money.format(r.expenses), Modifier.weight(1f), x.expense)
            Stat("נשאר", Money.format(r.net), Modifier.weight(1f), if (r.net >= 0) x.income else x.expense)
        }
        Hint("${r.lines.size} תנועות · נקרא מ${r.source}")
        if (r.internalIn + r.internalOut > 0) Hint("לא נספרו: העברות לחיסכון ${ltr(Money.format(r.internalOut))}, משיכות מחיסכון ${ltr(Money.format(r.internalIn))}. " +
            "זה כסף שעובר בין החשבונות שלך, לא הכנסה ולא הוצאה.")
        val checks = if (r.matchesReported()) emptyList() else listOfNotNull(
            r.reportedIncome?.let { "בדף כתוב סה״כ זכות ${ltr(Money.format(it))}" },
            r.reportedExpenses?.let { "בדף כתוב סה״כ חובה ${ltr(Money.format(it))}" },
        )
        if (checks.isNotEmpty()) Text(checks.joinToString(" · ") + ". כנראה חלק מהשורות לא נקראו, כדאי לבדוק את הרשימה.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else if (r.reportedIncome != null || r.reportedExpenses != null) Hint("תואם לסיכום שמודפס בדף ✓")
    }

    if (multi) {
        SectionTitle("לפי חודשים")
        LifeCard {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                Text("חודש", Modifier.weight(1.3f), style = MaterialTheme.typography.labelMedium)
                Text("נכנס", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text("יצא", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text("נשאר", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            r.months.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(Fmt.month(m.month), Modifier.weight(1.3f))
                    Text(ltr(Money.format(m.income)), Modifier.weight(1f), color = x.income)
                    Text(ltr(Money.format(m.expenses)), Modifier.weight(1f), color = x.expense)
                    Text(ltr(Money.format(m.net)), Modifier.weight(1f), color = if (m.net >= 0) x.income else x.expense)
                }
            }
            if (first != null && first.dayOfMonth > 1 || last != null && last.dayOfMonth < last.lengthOfMonth())
                Hint("החודש הראשון והאחרון חלקיים: הדף מתחיל ב־${first?.let(Fmt::short)} ונגמר ב־${last?.let(Fmt::short)}.")
        }
    }

    if (r.expectedNext.isNotEmpty()) {
        SectionTitle("צפי לחודש הבא")
        LifeCard {
            Row(Modifier.fillMaxWidth()) {
                Stat("הכנסות קבועות", Money.format(r.expectedIncome), Modifier.weight(1f), x.income)
                Stat("הוצאות קבועות", Money.format(r.expectedExpenses), Modifier.weight(1f), x.expense)
            }
            Hint("לפי משכורת, הוראות קבע, חשבונות ומנויים שהופיעו החודש: " + r.expectedNext.take(6).joinToString(", ") { it.description.take(20) } +
                if (r.expectedNext.size > 6) " ועוד" else "")
        }
    }

    val cats = r.byCategory
    if (cats.isNotEmpty()) {
        SectionTitle("על מה הלך הכסף")
        LifeCard {
            cats.forEach { (cat, sum) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(cat, Modifier.weight(1f))
                    Text(ltr(Money.format(sum)), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

    SectionTitle("התנועות")
    Hint("לחיצה על שורה מחליפה: הוצאה ← הכנסה ← העברה בין החשבונות שלך (לא נספרת). ✕ מוחק שורה.")
    LifeCard {
        r.lines.forEachIndexed { i, l ->
            LineRow(l, onToggle = {
                onChange(r.copy(lines = r.lines.toMutableList().also { it[i] = next(l) }))
            }, onRemove = { onChange(r.copy(lines = r.lines.filterIndexed { j, _ -> j != i })) })
        }
    }
}

/** Tap cycle: expense → income → own-account transfer → expense. */
private fun next(l: StatementLine): StatementLine = when {
    l.internal -> StatementLine(l.date, l.description, l.agorot, income = false, internal = false)
    l.income -> l.copy(internal = true)
    else -> StatementLine(l.date, l.description, l.agorot, income = true, internal = false)
}

@Composable
private fun LineRow(l: StatementLine, onToggle: () -> Unit, onRemove: () -> Unit) {
    val x = LocalExtra.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(l.description, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(listOfNotNull(l.date?.let(Fmt::short), if (l.internal) "בין החשבונות שלך" else l.category).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(ltr((if (l.income) "+" else "−") + Money.format(l.agorot)),
            color = if (l.internal) MaterialTheme.colorScheme.onSurfaceVariant else if (l.income) x.income else x.expense)
        IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "מחיקת השורה") }
    }
}

@Composable
private fun Hint(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
