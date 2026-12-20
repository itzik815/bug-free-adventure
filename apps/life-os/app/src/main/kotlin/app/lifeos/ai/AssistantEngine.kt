package app.lifeos.ai

import app.lifeos.AppContainer
import app.lifeos.data.ActionStatus
import app.lifeos.data.AiActionEntity
import app.lifeos.data.AiMessageEntity
import app.lifeos.data.ChatRole
import app.lifeos.data.EventEntity
import app.lifeos.data.ReminderEntity
import app.lifeos.data.SnapshotSource
import app.lifeos.data.TaskEntity
import app.lifeos.domain.Assistant
import app.lifeos.domain.AssistantReply
import app.lifeos.domain.FinanceStats
import app.lifeos.domain.ProposedAction
import app.lifeos.domain.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import app.lifeos.security.ApiKeyStore
import kotlinx.coroutines.flow.first
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** Action types the app knows how to execute. Anything else from a server is ignored. */
val KNOWN_ACTIONS = setOf("create_task", "create_reminder", "create_event")

object AssistantEngine {
    fun encode(p: Map<String, String>) = p.entries.joinToString("\n") { "${it.key}=${it.value.replace("\n", " ")}" }
    fun decode(s: String): Map<String, String> = s.lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }

    /** Handles one user message: stores it, gets a reply (server if configured, else local), stores reply and pending actions. */
    suspend fun send(c: AppContainer, text: String): String? {
        val db = c.db.ai()
        val history = db.messages().first().map { ClaudeDirect.Turn(it.role == ChatRole.USER, it.text) }
        db.insertMessage(AiMessageEntity(role = ChatRole.USER, text = text))
        val snap = SnapshotSource.now(c)
        val url = c.settings.current().aiServerUrl
        val key = ApiKeyStore.load(c.context)
        var note: String? = null
        val reply = when {
            !key.isNullOrBlank() -> try {
                ClaudeDirect.ask(key, text, snap, history)
            } catch (e: ClaudeDirect.Failure) {
                note = e.message + " עניתי במצב בסיסי."
                local(text, snap, history)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Never crash the chat on an unexpected SDK/runtime error; show it so it can be reported.
                note = "תקלה בחיבור ל־Claude (${e.javaClass.simpleName}: ${e.message?.take(120)}). עניתי במצב בסיסי."
                local(text, snap, history)
            }
            url.isNotBlank() -> runCatching { Remote.ask(url, text, snap) }.getOrElse {
                note = "השרת לא זמין (${it.message ?: "שגיאה"}), עניתי במצב בסיסי."
                local(text, snap, history)
            }
            else -> local(text, snap, history)
        }
        val id = db.insertMessage(AiMessageEntity(role = ChatRole.ASSISTANT, text = reply.text))
        reply.actions.filter { it.type in KNOWN_ACTIONS }.forEach {
            db.insertAction(AiActionEntity(messageId = id, type = it.type, payload = encode(it.payload), summary = it.summary, status = ActionStatus.PENDING))
        }
        return note
    }

    /** The on-device assistant. Doesn't repeat the long help text twice in a row. */
    internal fun local(text: String, snap: Snapshot, history: List<ClaudeDirect.Turn>): AssistantReply {
        val r = Assistant.respond(text, snap)
        if (r.understood) return r
        val helpShownLast = history.lastOrNull { !it.fromUser }?.text?.let { it == Assistant.HELP || it.startsWith(NOT_UNDERSTOOD) } == true
        return if (!helpShownLast) r else AssistantReply(
            "$NOT_UNDERSTOOD \"${text.take(60)}\".\nבמצב הבסיסי אני מבין רק בקשות כמו \"תוסיף משימה…\", \"תזכיר לי…\", \"תקבע פגישה…\" ושאלות על כסף, יעדים והיום.\n" +
                "כדי שאבין כל דבר שתגידו, מחברים את Claude: הגדרות ← העוזר ← מפתח API.",
            understood = false,
        )
    }

    const val NOT_UNDERSTOOD = "לא הבנתי את"

    /** Executes an approved action. Returns false if the payload was invalid. */
    suspend fun approve(c: AppContainer, a: AiActionEntity): Boolean {
        val p = decode(a.payload)
        val ok = runCatching {
            when (a.type) {
                "create_task" -> {
                    val title = p["title"]?.takeIf { it.isNotBlank() } ?: return@runCatching false
                    val date = p["date"]?.let(LocalDate::parse)
                    val time = p["time"]?.let(LocalTime::parse)
                    c.db.tasks().insert(TaskEntity(title = title, dueDate = date?.toEpochDay(), dueMinutes = time?.let { it.hour * 60 + it.minute }))
                    true
                }
                "create_reminder" -> {
                    val title = p["title"]?.takeIf { it.isNotBlank() } ?: return@runCatching false
                    val at = LocalDate.parse(p["date"]).atTime(LocalTime.parse(p["time"])).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                    c.db.reminders().insert(ReminderEntity(title = title, atMillis = at))
                    true
                }
                "create_event" -> {
                    val title = p["title"]?.takeIf { it.isNotBlank() } ?: return@runCatching false
                    val start = p["start"]!!.toLong(); val end = p["end"]!!.toLong()
                    if (end <= start) return@runCatching false
                    c.db.events().insert(EventEntity(title = title, startMillis = start, endMillis = end, reminderMinutes = 30))
                    true
                }
                else -> false
            }
        }.getOrDefault(false)
        c.db.ai().updateAction(a.copy(status = if (ok) ActionStatus.EXECUTED else ActionStatus.REJECTED, resolvedAt = System.currentTimeMillis()))
        if (ok) c.changed()
        return ok
    }

    suspend fun reject(c: AppContainer, a: AiActionEntity) =
        c.db.ai().updateAction(a.copy(status = ActionStatus.REJECTED, resolvedAt = System.currentTimeMillis()))
}

/**
 * Optional server (see backend/README.md). Contract:
 * POST {url}/assistant  {"message": "...", "context": {...}}  ->  {"reply": "...", "actions": [{"type","summary","payload":{}}]}
 * The app never holds a model API key; the server does.
 */
object Remote {
    suspend fun ask(base: String, message: String, s: Snapshot): AssistantReply = withContext(Dispatchers.IO) {
        require(base.startsWith("https://")) { "נדרשת כתובת https" }
        val conn = (URL(base.trimEnd('/') + "/assistant").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 10_000; readTimeout = 30_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            val body = JSONObject().put("message", message).put("context", context(s)).toString()
            conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val actions = json.optJSONArray("actions") ?: JSONArray()
            AssistantReply(
                json.optString("reply").ifBlank { "אין תשובה מהשרת." },
                (0 until actions.length()).mapNotNull { i ->
                    val a = actions.optJSONObject(i) ?: return@mapNotNull null
                    val p = a.optJSONObject("payload") ?: JSONObject()
                    ProposedAction(a.optString("type"), a.optString("summary"), p.keys().asSequence().associateWith { p.optString(it) })
                },
            )
        } finally { conn.disconnect() }
    }

    /** A compact summary of the user's data for the server: today and the coming week only. */
    internal fun context(s: Snapshot): JSONObject {
        val today = s.today
        val weekEnd = today.plusDays(7)
        val zone = s.zone
        val events = s.events.filter {
            val d = java.time.Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate()
            !d.isBefore(today) && d.isBefore(weekEnd)
        }
        val sum = FinanceStats.summary(YearMonth.from(today), s.transactions, s.budgets)
        return JSONObject()
            .put("now", s.now.atZone(zone).toLocalDateTime().withSecond(0).withNano(0).toString() + " (" + app.lifeos.ui.Fmt.dayName(today.dayOfWeek) + ")")
            .put("timezone", zone.id)
            .put("events", JSONArray(events.map { JSONObject().put("title", it.title).put("start", it.startMillis).put("end", it.endMillis) }))
            .put("openTasks", JSONArray(s.tasks.filter { !it.done }.take(50).map { JSONObject().put("title", it.title).put("due", it.dueDate?.let { d -> LocalDate.ofEpochDay(d).toString() }) }))
            .put("month", JSONObject().put("income", sum.income).put("expenses", sum.expenses).put("budget", sum.totalBudget)
                .put("byCategory", JSONArray(sum.byCategory.map { JSONObject().put("category", it.category).put("total", it.total) })))
            .put("goals", JSONArray(s.goals.map { JSONObject().put("title", it.title).put("target", it.target).put("current", it.current) }))
            .put("currency", "ILS_agorot")
    }
}
