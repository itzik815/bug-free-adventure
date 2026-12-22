package app.lifeos.domain

import app.lifeos.data.Area
import app.lifeos.data.BudgetEntity
import app.lifeos.data.EventEntity
import app.lifeos.data.GoalEntity
import app.lifeos.data.InventoryEntity
import app.lifeos.data.OrderEntity
import app.lifeos.data.OrderStatus
import app.lifeos.data.Priority
import app.lifeos.data.RecurringEntity
import app.lifeos.data.TaskEntity
import app.lifeos.data.TransactionEntity
import app.lifeos.data.TxKind
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/** Everything the assistant may look at. Built from the local database; nothing leaves the phone. */
data class Snapshot(
    val now: Instant,
    val zone: ZoneId,
    val events: List<EventEntity>,
    val tasks: List<TaskEntity>,
    val transactions: List<TransactionEntity>,
    val budgets: List<BudgetEntity>,
    val recurring: List<RecurringEntity>,
    val orders: List<OrderEntity>,
    val inventory: List<InventoryEntity>,
    val goals: List<GoalEntity>,
) {
    val today: LocalDate get() = now.atZone(zone).toLocalDate()
    val localTime: LocalTime get() = now.atZone(zone).toLocalTime()
}

/** An action the assistant prepared. It is only executed after the user approves it. */
data class ProposedAction(val type: String, val summary: String, val payload: Map<String, String>)

data class AssistantReply(val text: String, val actions: List<ProposedAction> = emptyList(), val understood: Boolean = true)

/** Amounts in speech/text: "50 שקל", "₪120", "35.5 ש״ח", "200 שקלים". Returns agorot and the matched text. */
object SpokenMoney {
    private val r = Regex("""(?:₪\s?(\d{1,7}(?:[.,]\d{1,2})?))|(?:(\d{1,7}(?:[.,]\d{1,2})?)\s?(₪|שקלים|שקל|ש״ח|ש"ח|שח)?)""")
    fun find(t: String): Pair<Long, String>? {
        // Prefer a number with a currency; else the first bare number that isn't part of a time or a date.
        val all = r.findAll(t).toList()
        val m = all.firstOrNull { it.groupValues[1].isNotEmpty() || it.groupValues[3].isNotEmpty() }
            ?: all.firstOrNull { mm -> val e = mm.range.last + 1; (e >= t.length || t[e] !in ":./") && (mm.range.first == 0 || t[mm.range.first - 1] !in ":./") }
            ?: return null
        val agorot = Money.parse(m.groupValues[1].ifEmpty { m.groupValues[2] }.replace(',', '.')) ?: return null
        return agorot to m.value.trim()
    }
}

/** Parses Hebrew date/time phrases: "מחר", "ביום חמישי", "ב־12.5", "בעוד 3 ימים", "בשעה 14:30". */
object HebrewWhen {
    private val days = listOf(
        "ראשון" to DayOfWeek.SUNDAY, "שני" to DayOfWeek.MONDAY, "שלישי" to DayOfWeek.TUESDAY,
        "רביעי" to DayOfWeek.WEDNESDAY, "חמישי" to DayOfWeek.THURSDAY, "שישי" to DayOfWeek.FRIDAY, "שבת" to DayOfWeek.SATURDAY,
    )

    data class Parsed(val date: LocalDate?, val time: LocalTime?, val rest: String)

    private val HOUR_WORDS = listOf(
        "אחת עשרה" to 11, "שתים עשרה" to 12, "שתיים עשרה" to 12, "אחת" to 1, "שתיים" to 2, "שתים" to 2, "שלוש" to 3, "ארבע" to 4,
        "חמש" to 5, "שש" to 6, "שבע" to 7, "שמונה" to 8, "תשע" to 9, "עשר" to 10,
    )

    /** "בשמונה", "בשמונה וחצי בערב", "ב-8 בבוקר", "ב8", "בצהריים". Returns the time and the matched text. */
    private fun spokenTime(rest: String): Pair<LocalTime, String>? {
        val words = HOUR_WORDS.joinToString("|") { it.first }
        val r = Regex("""\s(?:ב|ל)(?:־|-)?\s?(?:שעה\s)?($words|\d{1,2})(?=\s)(?!\s(?:שקל|שקלים|ש״ח|ש"ח|₪|ימים|יום|דקות|שעות|אחוז|קילו|ק"ג|יחידות|פעמים))(\s(?:ו)?(?:חצי|רבע))?(\s(?:בבוקר|בצהריים|בצהרים|אחר הצהריים|אחה״צ|בערב|בלילה))?""")
        val m = r.find(rest) ?: return Regex("""\s(?:ב)?צהריים(?=\s)""").find(rest)?.let { LocalTime.NOON to it.value }
        val raw = m.groupValues[1]
        var h = HOUR_WORDS.firstOrNull { it.first == raw }?.second ?: raw.toIntOrNull() ?: return null
        if (h > 23) return null
        // Digits with no part-of-day word could be a quantity ("ב-3 ימים" is handled elsewhere); require a cue for digits > 12 only.
        val min = when { m.groupValues[2].contains("חצי") -> 30; m.groupValues[2].contains("רבע") -> 15; else -> 0 }
        val part = m.groupValues[3]
        if (h in 1..11 && (part.contains("ערב") || part.contains("לילה") || part.contains("צהר") || part.contains("אחה"))) h += 12
        if (h == 12 && part.contains("לילה")) h = 0
        // No part of day: 1–6 is almost always afternoon in everyday speech.
        if (part.isBlank() && h in 1..6) h += 12
        return LocalTime.of(h, min) to m.value
    }

    /** [now] is used for "בעוד שעה". */
    fun parse(text: String, today: LocalDate, now: LocalTime? = null): Parsed {
        var rest = " $text "
        var date: LocalDate? = null
        var time: LocalTime? = null

        Regex("""\s(?:ב|ל)?(?:־|-)?\s?שעה\s(\d{1,2})(?::(\d{2}))?""").find(rest)?.let {
            time = LocalTime.of(it.groupValues[1].toInt().coerceIn(0, 23), it.groupValues[2].ifEmpty { "0" }.toInt().coerceIn(0, 59))
            rest = rest.replace(it.value, " ")
        }
        if (time == null) Regex("""\s(?:ב|ל)(?:־|-)?(\d{1,2}):(\d{2})""").find(rest)?.let {
            time = LocalTime.of(it.groupValues[1].toInt().coerceIn(0, 23), it.groupValues[2].toInt().coerceIn(0, 59))
            rest = rest.replace(it.value, " ")
        }
        if (time == null) spokenTime(rest)?.let { (t, matched) -> time = t; rest = rest.replace(matched, " ") }
        Regex("""\sבעוד\s(חצי שעה|שעה|שעתיים|(\d+)\s(?:דקות|דק׳|שעות))(?=\s)""").find(rest)?.let {
            val mins = when {
                it.groupValues[1] == "חצי שעה" -> 30L
                it.groupValues[1] == "שעה" -> 60L
                it.groupValues[1] == "שעתיים" -> 120L
                it.value.contains("דק") -> it.groupValues[2].toLong()
                else -> it.groupValues[2].toLong() * 60
            }
            val at = LocalDateTime.of(today, now ?: LocalTime.NOON).plusMinutes(mins)
            if (time == null) { time = at.toLocalTime().withSecond(0).withNano(0); if (date == null && at.toLocalDate() != today) date = at.toLocalDate() }
            rest = rest.replace(it.value, " ")
        }
        Regex("""\s(?:ל|ב)?(?:־|-)?(\d{1,2})[./](\d{1,2})(?:[./](\d{2,4}))?(?=\s)""").find(rest)?.let {
            val d = it.groupValues[1].toInt(); val m = it.groupValues[2].toInt()
            val y = it.groupValues[3].ifEmpty { null }?.toInt()?.let { yy -> if (yy < 100) 2000 + yy else yy }
            runCatching {
                var candidate = LocalDate.of(y ?: today.year, m, d)
                if (y == null && candidate.isBefore(today)) candidate = candidate.plusYears(1)
                date = candidate
                rest = rest.replace(it.value, " ")
            }
        }
        if (date == null) Regex("""\sבעוד\s(\d+)\sימים""").find(rest)?.let {
            date = today.plusDays(it.groupValues[1].toLong()); rest = rest.replace(it.value, " ")
        }
        if (date == null) {
            for ((word, d) in listOf("מחרתיים" to 2L, "מחר" to 1L, "היום" to 0L, "הערב" to 0L)) {
                val r = Regex("""\s(?:ל|ב)?$word(?=\s)""")
                r.find(rest)?.let { date = today.plusDays(d); rest = rest.replace(it.value, " ") }
                if (date != null) {
                    if (word == "הערב" && time == null) time = LocalTime.of(20, 0)
                    break
                }
            }
        }
        if (date == null) for ((word, dow) in days) {
            val r = Regex("""\s(?:(?:ב|ל)יום\s|ב(?=$word\s))$word(?=\s)""")
            r.find(rest)?.let {
                date = today.with(TemporalAdjusters.next(dow)).let { d -> if (today.dayOfWeek == dow) today.plusWeeks(1) else d }
                rest = rest.replace(it.value, " ")
            }
            if (date != null) break
        }
        if (date == null && Regex("""\sבשבוע הבא(?=\s)""").containsMatchIn(rest)) {
            date = today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
            rest = rest.replace(Regex("""\sבשבוע הבא(?=\s)"""), " ")
        }
        return Parsed(date, time, rest.replace(Regex("\\s+"), " ").trim())
    }
}

object Assistant {
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    private val dm = DateTimeFormatter.ofPattern("d.M")

    fun respond(input: String, s: Snapshot): AssistantReply {
        val t = normalize(input)
        return when {
            Regex("^(תודה|תודה רבה|תודות|יופי|מעולה|אחלה|סבבה|מצוין)( לך)?$").matches(t) -> AssistantReply(THANKS.random())
            Regex("^(היי|הי|שלום|מה שלומך|מה נשמע|מה קורה|בוקר טוב|ערב טוב|צהריים טובים|לילה טוב)$").matches(t) -> AssistantReply(greeting(s))
            LIST_CUE.containsMatchIn(t) -> addToList(input, s)
            EXPENSE_CUE.containsMatchIn(t) && SpokenMoney.find(t).let { it != null && (it.second.any { c -> !c.isDigit() && c != '.' && c != ',' } || !t.startsWith("קניתי")) } ->
                addMoney(t, s, income = false)
            INCOME_CUE.containsMatchIn(t) && SpokenMoney.find(t) != null -> addMoney(t, s, income = true)
            Regex("^(מה|אילו)\\s+(המשימות|משימות)|^משימות פתוחות|^מה (אני צריך|צריך) לעשות$").containsMatchIn(t) -> openTasks(s)
            Regex("^מה (יש לי|מתוכנן|קורה|יש)\\s").containsMatchIn(t) && HebrewWhen.parse(t, s.today, s.localTime).date.let { it != null && it != s.today } ->
                agenda(HebrewWhen.parse(t, s.today, s.localTime).date!!, s)
            t.startsWith("תוסיף משימה") || t.startsWith("הוסף משימה") || t.startsWith("תוסיפי משימה") || t.startsWith("צור משימה") ->
                addTask(t.substringAfter("משימה").trim(), s)
            t.startsWith("תזכיר לי") || t.startsWith("תזכירי לי") || t.startsWith("הזכר לי") ->
                addReminder(t.substringAfter("לי").trim(), s)
            t.startsWith("תקבע") || t.startsWith("קבע") || t.startsWith("תוסיף פגישה") || t.startsWith("תוסיף אירוע") ->
                addEvent(t.replaceFirst(Regex("^(תקבע|קבע|תוסיף פגישה|תוסיף אירוע)( לי)?( פגישה)?"), "").trim(), s)
            Regex("כמה (הוצאתי|הוצאנו|הלך)").containsMatchIn(t) -> spending(s)
            Regex("כמה (הכנסתי|הרווחתי|נכנס)").containsMatchIn(t) -> income(s)
            Regex("לחסוך|חיסכון|לקצץ").containsMatchIn(t) -> savings(s)
            Regex("זמן פנוי|חלון פנוי|מתי אני פנוי").containsMatchIn(t) -> freeTime(t, s)
            Regex("תכנן|מה יש לי היום|סדר יום|מה אני צריך היום").containsMatchIn(t) -> planDay(s)
            Regex("השבוע|שבוע הזה").containsMatchIn(t) -> week(s)
            Regex("עסק|הזמנות|מלאי|לקוחות").containsMatchIn(t) -> business(s)
            Regex("מטר(ה|ות)|יעד").containsMatchIn(t) -> goals(s)
            // "לקנות חלב מחר", "צריך להתקשר לאמא": an infinitive is almost always a to-do.
            NEED.containsMatchIn(t) -> addTask(NEED.replace(t, ""), s)
            Regex("^ל(קנות|התקשר|שלם|סדר|הזמין|שלוח|כתוב|בדוק|נקות|תקן|הביא|קחת|אסוף|החזיר|הכין)(?=\\s|$)").containsMatchIn(t) -> addTask(t, s)
            // "תור לרופא מחר ב-10", "פגישה עם דני בשלישי בשמונה"
            Regex("^(פגישה|תור|אירוע|ישיבה|שיחה|חתונה|בר מצווה|בת מצווה|ברית|אסיפה|שיעור)(?=\\s)").containsMatchIn(t) -> {
                val p = HebrewWhen.parse(t, s.today, s.localTime)
                if (p.date != null && p.time != null) addEvent(t, s) else addTask(t, s)
            }
            // Anything with a day or a time in it is most likely something to do then.
            HebrewWhen.parse(t, s.today, s.localTime).let { (it.date != null || it.time != null) && it.rest.length >= 3 } -> addTask(t, s)
            else -> AssistantReply(HELP, understood = false)
        }
    }

    /** Turns spoken / casual phrasing ("תוכל בבקשה לרשום לי משימה…") into the forms [respond] understands. */
    fun normalize(input: String): String {
        var t = input.replace('?', ' ').replace('!', ' ').replace(',', ' ').replace(Regex("\\s+"), " ").trim()
        t = t.replaceFirst(Regex("^(היי|הי|שלום)\\s+"), "")
        t = t.replaceFirst(Regex("^(תוכל|תוכלי|אתה יכול|את יכולה|אפשר)\\s+(בבקשה\\s+)?(ל)?"), "")
        t = t.replaceFirst(Regex("^בבקשה\\s+"), "").replace(Regex("\\s+בבקשה$"), "")
        // "לרשום משימה" after "תוכל" → imperative
        t = t.replaceFirst(Regex("^(הוסיף|רשום|לרשום|להוסיף|להכניס|הכניס)\\s"), "תוסיף ")
        t = t.replaceFirst(Regex("^(תוסיף|תוסיפי|תרשום|תרשמי|תכניס|תכניסי|צור|תיצור|תפתח)\\s+(לי\\s+)?(עוד\\s+)?משימה(\\s+חדשה)?"), "תוסיף משימה")
        t = t.replaceFirst(Regex("^משימה חדשה"), "תוסיף משימה")
        t = t.replaceFirst(Regex("^(תוסיף|תוסיפי|תעשה|תעשי|תרשום|תכניס|תקבע|קבע|צור)\\s+(לי\\s+)?תזכורת(\\s+ש|\\s+ל|\\s+)?"), "תזכיר לי ")
        t = t.replaceFirst(Regex("^(להזכיר|תזכור)\\s+לי"), "תזכיר לי")
        t = t.replaceFirst(Regex("^(תרשום|תכניס|תוסיף|תוסיפי)\\s+(לי\\s+)?(פגישה|אירוע)"), "תקבע פגישה")
        t = t.replaceFirst(Regex("^(לקבוע|תקבעי)"), "תקבע")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private val THANKS = listOf("בשמחה!", "תמיד כאן.", "בכיף. עוד משהו?")
    private val LIST_CUE = Regex("(ל|ב)רשימ(ת|ה)(\\s+ה)?\\s?קניות|לקניות|לרשימה|לסל")
    private val EXPENSE_CUE = Regex("^(הוצאתי|שילמתי|קניתי|הוצאה|עלה לי|עלתה לי|עלו לי|תרשום הוצאה|תוסיף הוצאה)")
    private val INCOME_CUE = Regex("^(קיבלתי|הכנסתי|נכנסו|נכנס לי|הכנסה|הרווחתי|תרשום הכנסה|תוסיף הכנסה)")

    private fun greeting(s: Snapshot): String {
        val h = s.localTime.hour
        val hello = when (h) { in 5..11 -> "בוקר טוב"; in 12..16 -> "צהריים טובים"; in 17..21 -> "ערב טוב"; else -> "לילה טוב" }
        val today = s.tasks.count { !it.done && it.dueDate != null && it.dueDate <= s.today.toEpochDay() }
        val extra = if (today > 0) " יש לך $today משימות להיום." else ""
        return "$hello!$extra אפשר להגיד לי למשל \"הוצאתי 50 שקל על פיצה\" או \"תוסיף חלב לרשימת הקניות\"."
    }

    /** "תוסיף חלב, לחם וביצים לרשימת הקניות" → one list action. Uses the raw input to keep commas. */
    private fun addToList(raw: String, s: Snapshot): AssistantReply {
        var body = normalize(raw.replace(",", " ¦ ").replace("،", " ¦ "))
        body = body.replace(LIST_CUE, " ")
            .replaceFirst(Regex("^(תוסיף|תוסיפי|תרשום|תכניס|שים|תשים|צריך|צריכה|לקנות|אני צריך|אני צריכה)(\\s+לי)?(\\s+לקנות)?\\s*"), "")
            .replace(Regex("^(את|גם)\\s+"), "")
        val items = body.split(Regex("\\s*¦\\s*|\\s+ו(?=\\S)|\\s+וגם\\s+"))
            .map { it.trim().removePrefix("ו").trim() }.filter { it.length >= 2 }
        if (items.isEmpty()) return AssistantReply("מה להוסיף לרשימה? למשל: תוסיף חלב ולחם לרשימת הקניות.", understood = false)
        return AssistantReply(
            "הכנתי ${if (items.size == 1) "פריט" else "${items.size} פריטים"} לרשימת הקניות.",
            listOf(ProposedAction("add_to_list", "לרשימת הקניות: ${items.joinToString(", ")}", mapOf("items" to items.joinToString("|"), "list" to "קניות"))),
        )
    }

    private val CATEGORY_WORDS = listOf(
        "בריאות" to "סופר.?פארם|ניו.?פארם|בית מרקחת",
        "מזון" to "שופרסל|רמי לוי|יוחננוף|ויקטורי|אושר עד|יינות ביתן|טיב טעם|חצי חינם|קרפור|מחסני השוק|am:?pm|סופר|מכולת|אוכל|פיצה|מסעדה|קפה|שוק|ירקות|לחם|חלב|בשר|שווארמה|פלאפל|המבורגר|סושי|ארוחה|משלוח אוכל",
        "תחבורה" to "דלק|סונול|דור אלון|(?<!\\S)פז(?!\\S)|yellow|gett|גט טקסי|בנזין|חניה|חנייה|רכבת|אוטובוס|מונית|רב.?קו|טסט|מוסך|צמיגים|כביש 6",
        "חשבונות" to "חשמל|מים|ארנונה|גז|אינטרנט|טלפון|סלולר|ועד בית|ביטוח",
        "דיור" to "שכירות|שכר דירה|משכנתא|תיקון|אינסטלטור|חשמלאי|רהיט",
        "בריאות" to "רופא|תרופות|בית מרקחת|סופר.?פארם|קופת חולים|שיניים|משקפיים|טיפול",
        "ביגוד" to "בגד|בגדים|נעליים|חולצה|מכנסיים|שמלה|מעיל",
        "חינוך" to "שכר לימוד|ספרים|קורס|חוג|מורה|גן|בית ספר|ישיבה",
        "ילדים" to "טיטולים|חיתולים|צעצוע|בייביסיטר|מטפלת",
        "בילוי" to "סרט|קולנוע|הופעה|טיול|חופשה|מלון|נטפליקס",
        "מתנות" to "מתנה|מתנות|שי",
        "תרומות" to "צדקה|תרומה|מעשר|גמ\"ח",
    )
    /** The finance category that a free-text description fits ("אחר" if none). */
    fun categoryOf(text: String): String = CATEGORY_WORDS.firstOrNull { (_, w) -> Regex(w).containsMatchIn(text) }?.first ?: "אחר"

    private val INCOME_WORDS = listOf("משכורת" to "משכורת|שכר|תלוש", "עסק" to "לקוח|הזמנה|עסק|מכירה|עבודה", "החזרים" to "החזר|זיכוי", "מתנות" to "מתנה")

    private fun addMoney(t: String, s: Snapshot, income: Boolean): AssistantReply {
        val m = SpokenMoney.find(t)!!
        val rest0 = t.replace(m.second, " ").replace(if (income) INCOME_CUE else EXPENSE_CUE, " ")
        val p = HebrewWhen.parse(rest0, s.today, s.localTime)
        val note = p.rest.replace(Regex("^(על|ב|עבור|מ|מה|את)\\s+"), "").replace(Regex("\\s+(על|ב|עבור)$"), "").trim()
        val words = if (income) INCOME_WORDS else CATEGORY_WORDS
        val category = words.firstOrNull { (_, w) -> Regex(w).containsMatchIn(t) }?.first ?: if (income) "אחר" else "אחר"
        val date = p.date?.takeIf { !it.isAfter(s.today) } ?: s.today
        val shekels = Money.format(m.first)
        val kind = if (income) "הכנסה" else "הוצאה"
        return AssistantReply(
            "הכנתי $kind של $shekels. ${if (category == "אחר" && !income) "לא זיהיתי קטגוריה, אפשר לשנות אחרי האישור בכספים." else ""}".trim(),
            listOf(ProposedAction(if (income) "create_income" else "create_expense",
                "$kind: $shekels · $category${if (note.isNotBlank()) " · $note" else ""}${if (date != s.today) " · ${describeDate(date, s.today)}" else ""}",
                mapOf("amount" to m.first.toString(), "category" to category, "note" to note, "date" to date.toString()))),
        )
    }

    private fun openTasks(s: Snapshot): AssistantReply {
        val open = s.tasks.filter { !it.done }.sortedWith(compareBy<app.lifeos.data.TaskEntity> { it.dueDate ?: Long.MAX_VALUE }.thenByDescending { it.priority })
        if (open.isEmpty()) return AssistantReply("אין משימות פתוחות. כל הכבוד!")
        val lines = open.take(8).joinToString("\n") { t ->
            "• ${t.title}" + (t.dueDate?.let { d -> " (${describeDate(LocalDate.ofEpochDay(d), s.today)})" } ?: "")
        }
        return AssistantReply("יש ${open.size} משימות פתוחות:\n$lines" + if (open.size > 8) "\nועוד ${open.size - 8}." else "")
    }

    private fun agenda(day: LocalDate, s: Snapshot): AssistantReply {
        val from = dayStart(day, s.zone); val to = dayStart(day.plusDays(1), s.zone)
        val ev = s.events.filter { it.startMillis < to && it.endMillis > from }.sortedBy { it.startMillis }
        val tasks = s.tasks.filter { !it.done && it.dueDate == day.toEpochDay() }
        if (ev.isEmpty() && tasks.isEmpty()) return AssistantReply("${describeDate(day, s.today).replaceFirstChar { it }} אין כלום ביומן. יום פנוי.")
        val lines = ev.map { "• ${if (it.allDay) "כל היום" else java.time.Instant.ofEpochMilli(it.startMillis).atZone(s.zone).toLocalTime().format(hhmm)} ${it.title}" } +
            tasks.map { "☐ ${it.title}" }
        return AssistantReply("${describeDate(day, s.today)}:\n" + lines.joinToString("\n"))
    }

    private val NEED = Regex("^((אני|אנחנו)\\s+)?(צריך|צריכה|צריכים|חייב|חייבת|לא לשכוח)\\s+(?=ל)")

    const val HELP = "אני העוזר החינמי שעובד בטלפון, בלי אינטרנט. אפשר להגיד או לכתוב למשל:\n" +
        "• תור לרופא מחר ב-10\n• לשלם ארנונה ביום חמישי\n• תזכיר לי בשמונה בערב להתקשר לאמא\n" +
        "• הוצאתי 50 שקל על פיצה\n• קיבלתי 3000 שקל משכורת\n• תוסיף חלב ולחם לרשימת הקניות\n" +
        "• מה יש לי מחר? · מה המשימות שלי? · כמה הוצאתי החודש? · איפה אפשר לחסוך?"

    private fun dayStart(d: LocalDate, z: ZoneId) = d.atStartOfDay(z).toInstant().toEpochMilli()

    private fun addTask(text: String, s: Snapshot): AssistantReply {
        val p = HebrewWhen.parse(text, s.today, s.localTime)
        val title = p.rest
        if (title.isBlank()) return AssistantReply("מה המשימה? למשל: תוסיף משימה לשלם חשבון חשמל מחר.", understood = false)
        val payload = buildMap {
            put("title", title)
            p.date?.let { put("date", it.toString()) }
            p.time?.let { put("time", it.toString()) }
        }
        val whenText = listOfNotNull(p.date?.let { describeDate(it, s.today) }, p.time?.format(hhmm)?.let { "בשעה $it" }).joinToString(" ")
        val summary = "משימה חדשה: $title" + if (whenText.isNotEmpty()) " · $whenText" else ""
        return AssistantReply("הכנתי משימה. היא תיווסף רק אחרי שתאשר.", listOf(ProposedAction("create_task", summary, payload)))
    }

    private fun addReminder(text: String, s: Snapshot): AssistantReply {
        val p = HebrewWhen.parse(text, s.today, s.localTime)
        if (p.rest.isBlank()) return AssistantReply("על מה להזכיר? למשל: תזכיר לי מחר בשעה 9 להתקשר ללקוח.", understood = false)
        val date = p.date ?: s.today
        var time = p.time ?: LocalTime.of(9, 0)
        if (LocalDateTime.of(date, time).atZone(s.zone).toInstant().isBefore(s.now) && p.date == null) {
            time = LocalTime.of(9, 0)
            return addReminderAt(p.rest, s.today.plusDays(1), time, s)
        }
        return addReminderAt(p.rest, date, time, s)
    }

    private fun addReminderAt(title: String, date: LocalDate, time: LocalTime, s: Snapshot): AssistantReply {
        val summary = "תזכורת: $title · ${describeDate(date, s.today)} בשעה ${time.format(hhmm)}"
        return AssistantReply(
            "הכנתי תזכורת. אשר כדי להפעיל אותה.",
            listOf(ProposedAction("create_reminder", summary, mapOf("title" to title, "date" to date.toString(), "time" to time.toString()))),
        )
    }

    private fun addEvent(text: String, s: Snapshot): AssistantReply {
        val p = HebrewWhen.parse(text, s.today, s.localTime)
        if (p.date == null || p.time == null || p.rest.isBlank())
            return AssistantReply("כדי לקבוע אירוע צריך שם, יום ושעה. למשל: תקבע פגישה עם דני ביום שלישי בשעה 11.", understood = false)
        val start = LocalDateTime.of(p.date, p.time).atZone(s.zone).toInstant().toEpochMilli()
        val end = start + 60 * 60_000
        val clash = s.events.filter { it.startMillis < end && it.endMillis > start }
        val warn = if (clash.isNotEmpty()) " שים לב: מתנגש עם ${clash.joinToString { it.title }}." else ""
        val summary = "אירוע: ${p.rest} · ${describeDate(p.date, s.today)} ${p.time.format(hhmm)}–${p.time.plusHours(1).format(hhmm)}"
        return AssistantReply(
            "הכנתי אירוע של שעה.$warn",
            listOf(ProposedAction("create_event", summary, mapOf("title" to p.rest, "start" to start.toString(), "end" to end.toString()))),
        )
    }

    private fun spending(s: Snapshot): AssistantReply {
        val m = YearMonth.from(s.today)
        val sum = FinanceStats.summary(m, s.transactions, s.budgets)
        if (sum.expenses == 0L) return AssistantReply("עוד לא נרשמו הוצאות החודש.")
        val prev = FinanceStats.summary(m.minusMonths(1), s.transactions, s.budgets)
        val change = FinanceStats.change(prev.expenses, sum.expenses)
        val top = sum.byCategory.filter { it.total > 0 }.take(3).joinToString("\n") { "• ${it.category}: ${Money.format(it.total)}" }
        val cmp = when {
            change == null -> ""
            change > 0 -> "\nזה $change% יותר מהחודש שעבר (באותה תקופה מלאה)."
            change < 0 -> "\nזה ${-change}% פחות מהחודש שעבר."
            else -> "\nבדיוק כמו בחודש שעבר."
        }
        return AssistantReply("החודש הוצאת ${Money.format(sum.expenses)}.$cmp\nהקטגוריות הגדולות:\n$top")
    }

    private fun income(s: Snapshot): AssistantReply {
        val sum = FinanceStats.summary(YearMonth.from(s.today), s.transactions, s.budgets)
        return AssistantReply("החודש נכנסו ${Money.format(sum.income)}, יצאו ${Money.format(sum.expenses)}. היתרה: ${Money.format(sum.balance)}.")
    }

    private fun savings(s: Snapshot): AssistantReply {
        val m = YearMonth.from(s.today)
        val sum = FinanceStats.summary(m, s.transactions, s.budgets)
        val lines = ArrayList<String>()
        sum.byCategory.filter { it.overBudget }.forEach {
            lines += "• ${it.category}: חרגת מהתקציב ב־${Money.format(it.total - (it.budget ?: 0))}"
        }
        FinanceStats.unusual(m, s.transactions).take(3).forEach {
            lines += "• הוצאה חריגה ב${it.tx.category}: ${Money.format(it.tx.amount)} (בדרך כלל כ־${Money.format(it.typical)})"
        }
        val subs = s.recurring.filter { it.active && it.kind == TxKind.EXPENSE }
        if (subs.isNotEmpty()) lines += "• יש לך ${subs.size} חיובים קבועים בסך ${Money.format(subs.sumOf { it.amount })} בחודש. כדאי לעבור עליהם ולבטל את מה שלא בשימוש."
        val biggest = sum.byCategory.firstOrNull { it.total > 0 && !it.overBudget }
        if (biggest != null) lines += "• הקטגוריה הגדולה ביותר החודש היא ${biggest.category} (${Money.format(biggest.total)}). הורדה של 10% שם תחסוך כ־${Money.format(biggest.total / 10)}."
        if (sum.byCategory.none { it.budget != null }) lines += "• עוד לא הגדרת תקציב לקטגוריות. תקציב חודשי הוא הדרך הכי טובה לראות איפה הכסף בורח."
        return AssistantReply(if (lines.isEmpty()) "אין לי מספיק נתונים עדיין. כדאי לרשום הוצאות כמה שבועות." else "מה שמצאתי:\n" + lines.joinToString("\n"))
    }

    private fun blocksFor(day: LocalDate, s: Snapshot): List<TimeBlock> {
        val from = dayStart(day, s.zone); val to = dayStart(day.plusDays(1), s.zone)
        return s.events.filter { !it.allDay && it.endMillis > from && it.startMillis < to }.map { TimeBlock("e${it.id}", it.title, it.startMillis, it.endMillis) } +
            s.tasks.filter { !it.done && it.dueDate == day.toEpochDay() && it.dueMinutes != null }.map {
                val st = from + it.dueMinutes!! * 60_000L
                TimeBlock("t${it.id}", it.title, st, st + 30 * 60_000)
            }
    }

    private fun freeTime(t: String, s: Snapshot): AssistantReply {
        val p = HebrewWhen.parse(t, s.today, s.localTime)
        val day = p.date ?: s.today
        val minutes = Regex("""(\d+)\s?דק""").find(t)?.groupValues?.get(1)?.toInt() ?: if (t.contains("שעתיים")) 120 else 60
        val start = maxOf(day.atTime(8, 0).atZone(s.zone).toInstant().toEpochMilli(), if (day == s.today) s.now.toEpochMilli() else 0)
        val end = day.atTime(20, 0).atZone(s.zone).toInstant().toEpochMilli()
        val slots = Conflicts.freeSlots(blocksFor(day, s), start, end, minutes)
        if (slots.isEmpty()) return AssistantReply("${describeDate(day, s.today)} אין חלון פנוי של $minutes דקות בין 8:00 ל־20:00.")
        val list = slots.take(4).joinToString("\n") { (a, b) -> "• ${fmt(a, s.zone)}–${fmt(b, s.zone)}" }
        return AssistantReply("חלונות פנויים ${describeDate(day, s.today)} (לפחות $minutes דקות):\n$list")
    }

    private fun fmt(ms: Long, z: ZoneId) = Instant.ofEpochMilli(ms).atZone(z).format(hhmm)

    private fun planDay(s: Snapshot): AssistantReply {
        val day = s.today
        val from = dayStart(day, s.zone); val to = dayStart(day.plusDays(1), s.zone)
        val events = s.events.filter { it.endMillis > from && it.startMillis < to }.sortedBy { it.startMillis }
        val overdue = s.tasks.filter { !it.done && it.dueDate != null && it.dueDate < day.toEpochDay() }
        val todayTasks = s.tasks.filter { !it.done && it.dueDate == day.toEpochDay() }
        val undated = s.tasks.filter { !it.done && it.dueDate == null && it.priority == Priority.HIGH }
        if (events.isEmpty() && todayTasks.isEmpty() && overdue.isEmpty() && undated.isEmpty())
            return AssistantReply("היום פנוי לגמרי: אין אירועים ואין משימות פתוחות. זה זמן טוב לעבוד על אחת המטרות שלך.")
        val sb = StringBuilder("התוכנית להיום:\n")
        events.forEach { sb.append("• ${if (it.allDay) "כל היום" else fmt(it.startMillis, s.zone)} ${it.title}\n") }
        val ordered = (overdue + todayTasks + undated).distinctBy { it.id }
            .sortedWith(compareByDescending<TaskEntity> { it.priority }.thenBy { it.dueMinutes ?: 24 * 60 })
        if (ordered.isNotEmpty()) {
            sb.append("\nמשימות לפי סדר חשיבות:\n")
            ordered.take(8).forEach {
                val tag = when {
                    it.dueDate != null && it.dueDate < day.toEpochDay() -> " (באיחור)"
                    it.priority == Priority.HIGH -> " (דחוף)"
                    else -> ""
                }
                sb.append("• ${it.dueMinutes?.let { m -> "%02d:%02d ".format(m / 60, m % 60) } ?: ""}${it.title}$tag\n")
            }
        }
        val conflicts = Conflicts.find(blocksFor(day, s))
        if (conflicts.isNotEmpty()) sb.append("\nשים לב להתנגשות: ${conflicts.first().a.title} ו${conflicts.first().b.title}.\n")
        val free = Conflicts.freeSlots(blocksFor(day, s), maxOf(s.now.toEpochMilli(), day.atTime(8, 0).atZone(s.zone).toInstant().toEpochMilli()),
            day.atTime(20, 0).atZone(s.zone).toInstant().toEpochMilli(), 45)
        if (free.isNotEmpty() && ordered.isNotEmpty()) sb.append("\nהחלון הפנוי הבא: ${fmt(free.first().first, s.zone)}–${fmt(free.first().second, s.zone)}. מתאים ל\"${ordered.first().title}\".")
        return AssistantReply(sb.toString().trim())
    }

    private fun week(s: Snapshot): AssistantReply {
        val end = s.today.plusDays(7)
        val tasks = s.tasks.filter { !it.done && (it.dueDate == null && it.priority == Priority.HIGH || it.dueDate != null && it.dueDate <= end.toEpochDay()) }
            .sortedWith(compareBy<TaskEntity> { it.dueDate ?: Long.MAX_VALUE }.thenByDescending { it.priority })
        val events = s.events.filter { it.startMillis in dayStart(s.today, s.zone) until dayStart(end, s.zone) }.sortedBy { it.startMillis }
        val payments = s.recurring.filter { it.active && it.kind == TxKind.EXPENSE }.filter {
            (0..6).any { d -> s.today.plusDays(d.toLong()).dayOfMonth == it.dayOfMonth }
        }
        if (tasks.isEmpty() && events.isEmpty() && payments.isEmpty()) return AssistantReply("השבוע הקרוב נקי: אין משימות דחופות, אירועים או חיובים.")
        val sb = StringBuilder()
        if (tasks.isNotEmpty()) sb.append("משימות חשובות:\n").append(tasks.take(8).joinToString("\n") { "• ${it.title}${it.dueDate?.let { d -> " · " + describeDate(LocalDate.ofEpochDay(d), s.today) } ?: ""}" }).append("\n\n")
        if (events.isNotEmpty()) sb.append("אירועים:\n").append(events.take(8).joinToString("\n") {
            val d = Instant.ofEpochMilli(it.startMillis).atZone(s.zone)
            "• ${describeDate(d.toLocalDate(), s.today)} ${if (it.allDay) "" else d.format(hhmm)} ${it.title}".replace("  ", " ")
        }).append("\n\n")
        if (payments.isNotEmpty()) sb.append("חיובים צפויים:\n").append(payments.joinToString("\n") { "• ${it.title}: ${Money.format(it.amount)} ב־${it.dayOfMonth} לחודש" })
        return AssistantReply(sb.toString().trim())
    }

    private fun business(s: Snapshot): AssistantReply {
        val open = s.orders.filter { it.status == OrderStatus.OPEN || it.status == OrderStatus.IN_PROGRESS }
        val shipped = s.orders.filter { it.status == OrderStatus.SHIPPED }
        val unpaid = s.orders.filter { !it.paid && it.status != OrderStatus.CANCELLED }
        val late = open.filter { it.dueDate != null && it.dueDate < s.today.toEpochDay() }
        val low = s.inventory.filter { it.quantity <= it.minQuantity }
        val m = YearMonth.from(s.today)
        val biz = FinanceStats.summary(m, s.transactions, emptyList(), Area.BUSINESS)
        val tasks = s.tasks.filter { !it.done && it.area == Area.BUSINESS }
        val sb = StringBuilder("מצב העסק:\n")
        sb.append("• הזמנות פתוחות: ${open.size}${if (late.isNotEmpty()) " (${late.size} באיחור)" else ""}\n")
        if (shipped.isNotEmpty()) sb.append("• במשלוח: ${shipped.size}\n")
        if (unpaid.isNotEmpty()) sb.append("• לא שולמו: ${unpaid.size} בסך ${Money.format(unpaid.sumOf { it.amount })}\n")
        sb.append("• החודש: הכנסות ${Money.format(biz.income)}, הוצאות ${Money.format(biz.expenses)}, רווח ${Money.format(biz.balance)}\n")
        if (low.isNotEmpty()) sb.append("• מלאי נמוך: ${low.joinToString { it.name }}\n")
        if (tasks.isNotEmpty()) sb.append("• משימות עסקיות פתוחות: ${tasks.size}")
        return AssistantReply(sb.toString().trim())
    }

    private fun goals(s: Snapshot): AssistantReply {
        if (s.goals.isEmpty()) return AssistantReply("עוד לא הגדרת מטרות. אפשר להוסיף במסך המטרות.")
        return AssistantReply("המטרות שלך:\n" + s.goals.joinToString("\n") {
            val pct = if (it.target > 0) (it.current / it.target * 100).toInt().coerceIn(0, 100) else 0
            "• ${it.title}: $pct%${it.dueDate?.let { d -> " · עד " + LocalDate.ofEpochDay(d).format(dm) } ?: ""}"
        })
    }

    fun describeDate(d: LocalDate, today: LocalDate): String = when (d) {
        today -> "היום"
        today.plusDays(1) -> "מחר"
        today.plusDays(2) -> "מחרתיים"
        today.minusDays(1) -> "אתמול"
        else -> if (d.isAfter(today) && d.isBefore(today.plusDays(7))) "ביום ${dayName(d.dayOfWeek)}" else "ב־${d.format(dm)}"
    }

    fun dayName(d: DayOfWeek) = when (d) {
        DayOfWeek.SUNDAY -> "ראשון"; DayOfWeek.MONDAY -> "שני"; DayOfWeek.TUESDAY -> "שלישי"
        DayOfWeek.WEDNESDAY -> "רביעי"; DayOfWeek.THURSDAY -> "חמישי"; DayOfWeek.FRIDAY -> "שישי"; DayOfWeek.SATURDAY -> "שבת"
    }
}
