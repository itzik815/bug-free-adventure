package app.lifeos.ai

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.lifeos.AppContainer
import app.lifeos.data.ActionStatus
import app.lifeos.data.AiActionEntity
import app.lifeos.data.AiMessageEntity
import app.lifeos.ui.collect
import app.lifeos.ui.container
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Hebrew speech-to-text through the system recognizer (Google / Samsung).
 * Returns a function that starts listening; [onText] gets the transcript, [onError] a Hebrew message.
 */
@Composable
fun rememberVoiceInput(onText: (String) -> Unit, onError: (String) -> Unit): () -> Unit {
    val text by rememberUpdatedState(onText)
    val err by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val heard = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (heard.isNullOrEmpty()) err("לא שמעתי כלום. נסו שוב, קרוב יותר לטלפון.") else text(heard)
    }
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "he-IL")
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "he-IL")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "מה לעשות?")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try { launcher.launch(intent) } catch (_: ActivityNotFoundException) {
            err("אין בטלפון זיהוי דיבור. אפשר להתקין את אפליקציית Google או להקליד.")
        }
    }
}

/** Sends [text] to the assistant and tracks a busy flag + error note. */
private class Sender(val c: AppContainer) {
    var busy by mutableStateOf(false)
    var note by mutableStateOf<String?>(null)
    suspend fun send(text: String, shared: Boolean = false) {
        val v = text.trim(); if (v.isEmpty() || busy) return
        busy = true; note = null
        note = runCatching { AssistantEngine.send(c, v.take(4000), shared) }.getOrElse { "משהו השתבש: ${it.message ?: "שגיאה"}" }
        busy = false
    }
}

/**
 * Floating assistant button shown above every screen. Tap opens a quick chat sheet,
 * long-press starts voice right away. It can be dragged anywhere on the screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FloatingAssistant(bottomInset: androidx.compose.ui.unit.Dp, onOpenFull: () -> Unit) {
    val c = container()
    val scope = rememberCoroutineScope()
    val sender = remember { Sender(c) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    val listen = rememberVoiceInput(
        onText = { heard -> sheet = true; scope.launch { sender.send(heard) } },
        onError = { sender.note = it; sheet = true },
    )
    val pending by collect(initial = 0) { db.ai().actions().map { l -> l.count { it.status == ActionStatus.PENDING } } }

    // Absolute (left-based) coordinates: in RTL a Start-aligned child would be offset from the right edge.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val d = LocalDensity.current
        val size = 60.dp
        val margin = with(d) { 16.dp.toPx() }
        val sizePx = with(d) { size.toPx() }
        val maxX = constraints.maxWidth - sizePx - margin
        val maxY = constraints.maxHeight - sizePx - margin - with(d) { bottomInset.toPx() }
        // Default: right edge (start in RTL), above the bottom bar and clear of screen FABs.
        var x by rememberSaveable { mutableFloatStateOf(-1f) }
        var y by rememberSaveable { mutableFloatStateOf(-1f) }
        val w = constraints.maxWidth.toFloat()
        fun px() = (if (x < 0f) maxX else x).coerceIn(margin, maxX.coerceAtLeast(margin))
        fun py() = (if (y < 0f) maxY - with(d) { 72.dp.toPx() } else y).coerceIn(margin, maxY.coerceAtLeast(margin))

        Box(
            Modifier
                .absoluteOffset { IntOffset(px().roundToInt(), py().roundToInt()) }
                .size(size)
                .shadow(10.dp, CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF1E2A4A), Color(0xFF3B4F8C))), CircleShape)
                .border(2.dp, Color(0xFFE2B857), CircleShape)
                .pointerInput(maxX, maxY) {
                    detectDragGestures(onDragEnd = {
                        // Snap to the nearer side.
                        x = if (px() + sizePx / 2 < w / 2) margin else maxX
                    }) { change, drag -> change.consume(); x = px() + drag.x; y = py() + drag.y }
                }
                .combinedClickable(onClick = { sheet = true }, onLongClick = listen, onLongClickLabel = "הקלטה")
                .semantics { contentDescription = "העוזר. לחיצה ארוכה להקלטה" },
            contentAlignment = Alignment.Center,
        ) {
            if (sender.busy) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            // Mic badge
            Box(
                Modifier.align(Alignment.BottomStart).size(22.dp).background(Color(0xFFE2B857), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Mic, contentDescription = null, tint = Color(0xFF1E2A4A), modifier = Modifier.size(14.dp)) }
            if (pending > 0) Box(
                Modifier.align(Alignment.TopStart).size(18.dp).background(MaterialTheme.colorScheme.error, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("$pending", color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.labelSmall) }
        }
    }

    if (sheet) QuickAssistantSheet(c, sender, listen, onDismiss = { sheet = false }, onOpenFull = { sheet = false; onOpenFull() })
}

/** Quick chat sheet on its own (used by the overlay window). [startVoice] starts listening once. */
@Composable
fun QuickAssistant(startVoice: Boolean, onDismiss: () -> Unit, onOpenFull: () -> Unit, sharedText: String? = null) {
    val c = container()
    val scope = rememberCoroutineScope()
    val sender = remember { Sender(c) }
    val listen = rememberVoiceInput(onText = { heard -> scope.launch { sender.send(heard) } }, onError = { sender.note = it })
    var voiceDone by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startVoice) { if (startVoice && !voiceDone) { voiceDone = true; listen() } }
    var sharedDone by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(sharedText) { if (!sharedText.isNullOrBlank() && !sharedDone) { sharedDone = true; sender.send(sharedText, shared = true) } }
    QuickAssistantSheet(c, sender, listen, onDismiss, onOpenFull)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAssistantSheet(c: AppContainer, sender: Sender, listen: () -> Unit, onDismiss: () -> Unit, onOpenFull: () -> Unit) {
    val scope = rememberCoroutineScope()
    val messages by collect(initial = emptyList<AiMessageEntity>()) { db.ai().messages() }
    val actions by collect(initial = emptyList<AiActionEntity>()) { db.ai().actions() }
    val recent = messages.takeLast(8)
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(recent.size, actions.size, sender.busy) { if (recent.isNotEmpty()) list.animateScrollToItem(recent.size) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("העוזר", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onOpenFull) { Icon(Icons.Default.OpenInFull, contentDescription = "פתיחת השיחה המלאה") }
            }
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 380.dp), state = list,
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (recent.isEmpty()) item {
                    Text("לחצו על המיקרופון ודברו, למשל: \"תוסיף משימה להתקשר לרואה החשבון מחר בשעה 10\".",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(recent, key = { it.id }) { m ->
                    Bubble(m)
                    actions.filter { it.messageId == m.id }.forEach { a ->
                        ActionCard(a, onApprove = { scope.launch { AssistantEngine.approve(c, a) } }, onReject = { scope.launch { AssistantEngine.reject(c, a) } })
                    }
                }
                if (sender.busy) item { CircularProgressIndicator(Modifier.padding(8.dp)) }
            }
            sender.note?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledIconButton(
                    onClick = listen, enabled = !sender.busy, modifier = Modifier.size(56.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFE2B857), contentColor = Color(0xFF1E2A4A)),
                ) { Icon(Icons.Default.Mic, contentDescription = "הקלטה", modifier = Modifier.size(28.dp)) }
                OutlinedTextField(
                    text, { text = it }, Modifier.weight(1f), placeholder = { Text("או כתבו כאן") }, shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { val t = text; text = ""; scope.launch { sender.send(t) } }), maxLines = 3,
                )
                IconButton(onClick = { val t = text; text = ""; scope.launch { sender.send(t) } }, enabled = text.isNotBlank() && !sender.busy) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "שליחה", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
