package app.lifeos.ai

import app.lifeos.domain.AssistantReply
import app.lifeos.domain.ProposedAction
import app.lifeos.domain.Snapshot
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Duration

/**
 * Talks to Claude straight from the phone with the user's own API key (Settings → העוזר).
 * Claude only PROPOSES actions; the app shows each one and runs it only after the user approves.
 */
object ClaudeDirect {
    const val MODEL = "claude-opus-5-5"

    /** One past turn, oldest first. */
    data class Turn(val fromUser: Boolean, val text: String)

    /** Raised with a Hebrew message the UI can show as is. */
    class Failure(message: String) : Exception(message)

    internal val SYSTEM = """
        אתה העוזר האישי באפליקציית LIFE OS. עונים בעברית טבעית, קצרה וישירה, בלי הקדמות.
        המשתמש מדבר או כותב בחופשיות, לפעמים דרך הקלטה, כך שייתכנו שגיאות זיהוי דיבור. הבן את הכוונה.
        מקבלים סיכום של המידע שלו: אירועים לשבוע הקרוב, משימות פתוחות, כספי החודש (באגורות; 100 אגורות = ₪1) ויעדים, ואת התאריך והשעה עכשיו.
        אל תמציא נתונים שלא מופיעים בסיכום. אם חסר מידע, תגיד בקצרה.
        כשהמשתמש מבקש לרשום, לקבוע, להזכיר או להוסיף משהו – הצע פעולה. הצעה היא לא ביצוע: המשתמש מאשר באפליקציה, אז אל תכתוב שכבר ביצעת.
        סוגי פעולות: create_task, create_reminder, create_event, create_expense, create_income, add_to_list. לכל פעולה summary בעברית שמתאר בדיוק מה ייווצר ומתי.
        create_task: title, date (YYYY-MM-DD או ריק), time (HH:MM או ריק).
        create_reminder: title, date (YYYY-MM-DD), time (HH:MM). אם לא נאמרה שעה, בחר 09:00 וכתוב את זה ב-summary.
        create_event: title, start ו-end כמילישניות epoch (מחרוזת), לפי אזור הזמן שבסיכום. בלי משך – שעה אחת.
        create_expense / create_income: amount באגורות (מחרוזת, 50 ש"ח = "5000"), category (הוצאות: מזון, דיור, חשבונות, תחבורה, בריאות, ביגוד, חינוך, ילדים, בילוי, מתנות, תרומות, עסק, אחר; הכנסות: משכורת, עסק, החזרים, מתנות, אחר), note, date (YYYY-MM-DD). title = תיאור קצר.
        add_to_list: items – פריטים לרשימת הקניות מופרדים ב-|, title = "רשימת קניות".
        אם המשתמש משתף הודעה (למשל מוואטסאפ), הבן ממנה מה צריך לעשות והצע פעולה מתאימה.
        תאריכים יחסיים ("מחר", "ביום שלישי") מחשבים לפי "now" שבסיכום. שדות לא רלוונטיים: מחרוזת ריקה. בלי פעולה: actions ריק.
    """.trimIndent()

    private val schema: Map<String, Any> = mapOf(
        "type" to "object",
        "additionalProperties" to false,
        "required" to listOf("reply", "actions"),
        "properties" to mapOf(
            "reply" to mapOf("type" to "string"),
            "actions" to mapOf(
                "type" to "array",
                "items" to mapOf(
                    "type" to "object",
                    "additionalProperties" to false,
                    "required" to listOf("type", "summary", "title", "date", "time", "start", "end", "amount", "category", "note", "items"),
                    "properties" to mapOf(
                        "type" to mapOf("type" to "string", "enum" to KNOWN_ACTIONS.toList()),
                        "summary" to mapOf("type" to "string"),
                        "title" to mapOf("type" to "string"),
                        "date" to mapOf("type" to "string"),
                        "time" to mapOf("type" to "string"),
                        "start" to mapOf("type" to "string"),
                        "end" to mapOf("type" to "string"),
                        "amount" to mapOf("type" to "string"),
                        "category" to mapOf("type" to "string"),
                        "note" to mapOf("type" to "string"),
                        "items" to mapOf("type" to "string"),
                    ),
                ),
            ),
        ),
    )

    private var cached: Pair<String, AnthropicClient>? = null

    private fun client(apiKey: String, baseUrl: String?): AnthropicClient {
        cached?.let { (k, c) -> if (k == apiKey + baseUrl) return c }
        val b = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(Duration.ofSeconds(180)).maxRetries(2)
        if (baseUrl != null) b.baseUrl(baseUrl)
        return b.build().also { cached = (apiKey + baseUrl) to it }
    }

    private fun call(apiKey: String, baseUrl: String?, params: MessageCreateParams) = try {
        client(apiKey, baseUrl).beta().messages().create(params)
    } catch (e: UnauthorizedException) {
        throw Failure("מפתח ה־API לא תקין. בדקו אותו בהגדרות ← העוזר.")
    } catch (e: PermissionDeniedException) {
        throw Failure("למפתח אין הרשאה. בדקו את החשבון ב־console.anthropic.com.")
    } catch (e: RateLimitException) {
        throw Failure("יותר מדי בקשות כרגע. נסו שוב בעוד דקה.")
    } catch (e: AnthropicServiceException) {
        val m = e.message.orEmpty()
        throw Failure(if ("credit" in m.lowercase()) "נגמר הקרדיט בחשבון Anthropic. אפשר להטעין ב־console.anthropic.com."
            else "שגיאה מ־Claude (${e.statusCode()}). נסו שוב.")
    } catch (e: AnthropicIoException) {
        throw Failure("אין חיבור לאינטרנט.")
    }

    private fun jsonFormat(schema: Map<String, Any>) = BetaJsonOutputFormat.builder().schema(BetaJsonOutputFormat.Schema.builder()
        .apply { schema.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) } }.build()).build()

    internal val STATEMENT_SYSTEM = """
        מקבלים דף חשבון בנק, פירוט כרטיס אשראי או סיכום חודשי (תמונה או PDF), בדרך כלל בעברית.
        העתק כל תנועה כפי שהיא מופיעה: date (YYYY-MM-DD), description (שם בית העסק או תיאור הפעולה, כמו שכתוב), amount (בשקלים, חיובי, עם נקודה עשרונית, למשל "125.90"), direction: "expense" לחובה/חיוב/משיכה, "income" לזכות/זיכוי/הפקדה/משכורת.
        בפירוט כרטיס אשראי כל השורות הוצאות, חוץ מזיכויים. אל תכלול שורות סיכום, יתרות או ריבית צפויה כתנועות.
        reported_income / reported_expenses: הסיכומים שמודפסים במסמך עצמו (סה"כ זכות / סה"כ חובה / סה"כ לחיוב), בשקלים; אם אין – מחרוזת ריקה.
        אל תמציא שורות. אם משהו לא קריא, דלג עליו.
    """.trimIndent()

    private val statementSchema: Map<String, Any> = mapOf(
        "type" to "object", "additionalProperties" to false,
        "required" to listOf("lines", "reported_income", "reported_expenses"),
        "properties" to mapOf(
            "reported_income" to mapOf("type" to "string"),
            "reported_expenses" to mapOf("type" to "string"),
            "lines" to mapOf("type" to "array", "items" to mapOf(
                "type" to "object", "additionalProperties" to false,
                "required" to listOf("date", "description", "amount", "direction"),
                "properties" to mapOf(
                    "date" to mapOf("type" to "string"),
                    "description" to mapOf("type" to "string"),
                    "amount" to mapOf("type" to "string"),
                    "direction" to mapOf("type" to "string", "enum" to listOf("income", "expense")),
                ),
            )),
        ),
    )

    /** Reads a statement (JPEG pages or one PDF) with Claude. More accurate than on-device OCR on photos. */
    suspend fun readStatement(apiKey: String, jpegs: List<ByteArray>, pdf: ByteArray?, baseUrl: String? = null): app.lifeos.domain.StatementResult? =
        withContext(Dispatchers.IO) {
            val b64 = java.util.Base64.getEncoder()
            val blocks = ArrayList<com.anthropic.models.beta.messages.BetaContentBlockParam>()
            if (pdf != null) blocks += com.anthropic.models.beta.messages.BetaContentBlockParam.ofDocument(
                com.anthropic.models.beta.messages.BetaRequestDocumentBlock.builder()
                    .source(com.anthropic.models.beta.messages.BetaBase64PdfSource.builder().data(b64.encodeToString(pdf)).build()).build())
            jpegs.forEach { j ->
                blocks += com.anthropic.models.beta.messages.BetaContentBlockParam.ofImage(
                    com.anthropic.models.beta.messages.BetaBase64ImageSource.builder()
                        .mediaType(com.anthropic.models.beta.messages.BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                        .data(b64.encodeToString(j)).build())
            }
            blocks += com.anthropic.models.beta.messages.BetaContentBlockParam.ofText("העתק את התנועות מהמסמך.")
            val p = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(16000L)
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).format(jsonFormat(statementSchema)).build())
                .system(STATEMENT_SYSTEM)
                .addUserMessageOfContentBlockParams(blocks)
                .build()
            val response = call(apiKey, baseUrl, p)
            if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) throw Failure("Claude לא קרא את המסמך. נסו קריאה במכשיר.")
            parseStatement(response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString(""))
        }

    internal fun parseStatement(text: String): app.lifeos.domain.StatementResult? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val arr = json.optJSONArray("lines") ?: return null
        val lines = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val amt = app.lifeos.domain.Statement.amount(o.optString("amount"))?.let { kotlin.math.abs(it) }?.takeIf { it > 0 } ?: return@mapNotNull null
            app.lifeos.domain.StatementLine(
                runCatching { java.time.LocalDate.parse(o.optString("date")) }.getOrNull(),
                o.optString("description").trim().ifEmpty { "תנועה" }, amt, o.optString("direction") == "income",
            )
        }
        if (lines.isEmpty()) return null
        fun rep(k: String) = app.lifeos.domain.Statement.amount(json.optString(k))?.let { kotlin.math.abs(it) }
        return app.lifeos.domain.StatementResult(lines, rep("reported_income"), rep("reported_expenses"), "Claude")
    }

    /** [baseUrl] is for tests only. */
    suspend fun ask(apiKey: String, message: String, s: Snapshot, history: List<Turn>, baseUrl: String? = null): AssistantReply =
        withContext(Dispatchers.IO) {
            val p = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(16000L)
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .outputConfig(BetaOutputConfig.builder()
                    .effort(BetaOutputConfig.Effort.LOW)
                    .format(jsonFormat(schema))
                    .build())
                .system(SYSTEM)
            // Earlier turns as plain text, so "and move it to 5" makes sense.
            history.takeLast(10).dropWhile { !it.fromUser }.forEach { t ->
                if (t.fromUser) p.addUserMessage(t.text) else p.addAssistantMessage(t.text)
            }
            p.addUserMessage("סיכום המידע של המשתמש (JSON):\n${Remote.context(s)}\n\nההודעה של המשתמש:\n$message")

            val response = call(apiKey, baseUrl, p.build())

            if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
                return@withContext AssistantReply("אני לא יכול לעזור בבקשה הזו.")
            }
            val text = response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            parse(text)
        }

    /** Turns the JSON answer into a reply + proposed actions; drops anything malformed. */
    internal fun parse(text: String): AssistantReply {
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: return AssistantReply("לא הצלחתי לנסח תשובה. אפשר לנסות שוב.")
        val arr = json.optJSONArray("actions")
        val actions = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val a = arr!!.optJSONObject(i) ?: return@mapNotNull null
            val type = a.optString("type")
            if (type !in KNOWN_ACTIONS || a.optString("title").isBlank()) return@mapNotNull null
            val payload = listOf("title", "date", "time", "start", "end", "amount", "category", "note", "items")
                .mapNotNull { k -> a.optString(k).trim().takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
            ProposedAction(type, a.optString("summary").ifBlank { payload["title"]!! }, payload)
        }
        return AssistantReply(json.optString("reply").ifBlank { "בסדר." }, actions)
    }
}
