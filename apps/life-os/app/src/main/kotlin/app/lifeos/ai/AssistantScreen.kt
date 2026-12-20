package app.lifeos.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.lifeos.data.ActionStatus
import app.lifeos.data.AiActionEntity
import app.lifeos.data.AiMessageEntity
import app.lifeos.data.ChatRole
import app.lifeos.ui.ConfirmDialog
import app.lifeos.ui.LocalExtra
import app.lifeos.ui.Pill
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.appSettings
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.label
import kotlinx.coroutines.launch

private val SUGGESTIONS = listOf("תכנן לי את היום", "כמה הוצאתי החודש?", "איפה אפשר לחסוך?", "תמצא לי זמן פנוי מחר", "מה חשוב השבוע?", "תסכם לי את מצב העסק", "איך אני עומד ביעדים?")

@Composable
fun AssistantScreen(back: () -> Unit, open: (String) -> Unit) {
    val c = container()
    val s = appSettings()
    val messages by collect(initial = emptyList<AiMessageEntity>()) { db.ai().messages() }
    val actions by collect(initial = emptyList<AiActionEntity>()) { db.ai().actions() }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var clear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    LaunchedEffect(messages.size, actions.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size) }

    fun send(t: String) {
        val v = t.trim(); if (v.isEmpty() || busy) return
        text = ""; busy = true; note = null
        scope.launch { note = AssistantEngine.send(c, v); busy = false }
    }
    val hasKey = remember { app.lifeos.security.ApiKeyStore.has(c.context) }
    val listen = rememberVoiceInput(onText = { send(it) }, onError = { note = it })

    ScreenScaffold("העוזר", onBack = back, actions = {
        if (messages.isNotEmpty()) IconButton(onClick = { clear = true }) { Icon(Icons.Default.DeleteSweep, contentDescription = "ניקוי השיחה") }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(
                        when {
                            hasKey -> "העוזר מחובר ל־Claude ומבין שפה חופשית. כל פעולה שהוא מכין מחכה לאישור שלך."
                            !s?.aiServerUrl.isNullOrBlank() -> "העוזר מחובר לשרת שהגדרת. ההודעה וסיכום קצר של השבוע נשלחים אליו. כל פעולה מחכה לאישור שלך."
                            else -> "מצב בסיסי: העוזר מבין רק כמה סוגי בקשות. כדי שיבין הכול, מחברים את Claude בהגדרות ← העוזר."
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(messages, key = { it.id }) { m ->
                    Bubble(m)
                    actions.filter { it.messageId == m.id }.forEach { a ->
                        ActionCard(a, onApprove = { scope.launch { AssistantEngine.approve(c, a) } }, onReject = { scope.launch { AssistantEngine.reject(c, a) } })
                    }
                }
                if (busy) item { CircularProgressIndicator(Modifier.padding(8.dp)) }
            }
            note?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SUGGESTIONS) { q -> AssistChip(onClick = { send(q) }, label = { Text(q) }) }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = listen, enabled = !busy) { Icon(Icons.Default.Mic, contentDescription = "הקלטה", tint = MaterialTheme.colorScheme.secondary) }
                OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("מה לעשות?") }, shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(text) }), maxLines = 4)
                IconButton(onClick = { send(text) }, enabled = text.isNotBlank() && !busy) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "שליחה", tint = MaterialTheme.colorScheme.primary) }
            }
        }
    }
    if (clear) ConfirmDialog("לנקות את השיחה?", "ההודעות והפעולות שלא אושרו יימחקו. מה שכבר בוצע נשאר.", "ניקוי",
        onConfirm = { clear = false; c.scope.launch { c.db.ai().clearActions(); c.db.ai().clearMessages() } }, onDismiss = { clear = false })
}

@Composable
internal fun Bubble(m: AiMessageEntity) {
    val mine = m.role == ChatRole.USER
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier.widthIn(max = 320.dp)
                .background(if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mine) 18.dp else 4.dp, bottomEnd = if (mine) 4.dp else 18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(m.text, color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun ActionCard(a: AiActionEntity, onApprove: () -> Unit, onReject: () -> Unit) {
    val x = LocalExtra.current
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f), RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.summary, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Pill(a.status.label, when (a.status) { ActionStatus.EXECUTED -> x.income; ActionStatus.REJECTED -> MaterialTheme.colorScheme.outline; else -> x.gold })
        }
        if (a.status == ActionStatus.PENDING) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onApprove) { Text("אישור וביצוע") }
            OutlinedButton(onClick = onReject) { Text("ביטול") }
        }
    }
}
