package app.lifeos

import app.lifeos.ai.AssistantEngine
import app.lifeos.data.Area
import app.lifeos.data.BudgetEntity
import app.lifeos.data.EventEntity
import app.lifeos.data.JewishReminderPrefs
import app.lifeos.data.PersonalDateEntity
import app.lifeos.data.PersonalDateKind
import app.lifeos.data.RecurringEntity
import app.lifeos.data.Repeat
import app.lifeos.data.TaskEntity
import app.lifeos.data.TransactionEntity
import app.lifeos.data.TxKind
import app.lifeos.domain.Assistant
import app.lifeos.domain.Conflicts
import app.lifeos.domain.FinanceStats
import app.lifeos.domain.HebrewWhen
import app.lifeos.domain.Insights
import app.lifeos.domain.JewishReminderPlanner
import app.lifeos.domain.Money
import app.lifeos.domain.Recurrence
import app.lifeos.domain.Snapshot
import app.lifeos.domain.TimeBlock
import app.lifeos.jewish.HebrewDate
import app.lifeos.jewish.Places
import app.lifeos.jewish.ZmanKey
import app.lifeos.jewish.ZmanimEngine
import app.lifeos.jewish.ZmanimSettings
import app.lifeos.jewish.JewishCalendarEngine
import app.lifeos.notifications.Alarm
import app.lifeos.notifications.ShabbatQuiet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

private val TLV: ZoneId = ZoneId.of("Asia/Jerusalem")

class MoneyTest {
    @Test fun format() {
        assertEquals("₪1,234", Money.format(123_400))
        assertEquals("₪1,234.50", Money.format(123_450))
        assertEquals("-₪80", Money.format(-8_000))
        assertEquals("₪0", Money.format(0))
    }

    @Test fun parse() {
        assertEquals(123_450L, Money.parse("1,234.5"))
        assertEquals(8_000L, Money.parse("₪80"))
        assertEquals(8_005L, Money.parse("80.05"))
        assertEquals(1L, Money.parse("0.005"))
        assertNull(Money.parse("0"))
        assertNull(Money.parse("-5"))
        assertNull(Money.parse("abc"))
        assertNull(Money.parse(""))
    }

    @Test fun roundTrip() {
        for (v in listOf(1L, 99L, 100L, 12_345L, 1_000_000L)) assertEquals(v, Money.parse(Money.toInput(v)))
    }
}

class ConflictsTest {
    private fun b(k: String, s: Int, e: Int) = TimeBlock(k, k, s * 60_000L, e * 60_000L)

    @Test fun overlapsOnly() {
        val c = Conflicts.find(listOf(b("a", 0, 60), b("b", 60, 120), b("c", 30, 90), b("d", 200, 210)))
        assertEquals(setOf("a-c", "c-b"), c.map { "${it.a.key}-${it.b.key}" }.toSet())
    }

    @Test fun freeSlots() {
        val slots = Conflicts.freeSlots(listOf(b("a", 60, 120), b("b", 100, 180)), 0, 300 * 60_000L, 30)
        assertEquals(listOf(0L to 60 * 60_000L, 180 * 60_000L to 300 * 60_000L), slots)
    }
}

class RecurrenceTest {
    @Test fun nextFire() {
        val at = LocalDate.of(2026, 1, 31).atTime(9, 0).atZone(TLV).toInstant().toEpochMilli()
        val now = LocalDate.of(2026, 3, 5).atStartOfDay(TLV).toInstant().toEpochMilli()
        assertNull(Recurrence.nextFire(at, Repeat.NONE, now, TLV))
        val monthly = Instant.ofEpochMilli(Recurrence.nextFire(at, Repeat.MONTHLY, now, TLV)!!).atZone(TLV)
        assertEquals(LocalDate.of(2026, 3, 31), monthly.toLocalDate()) // from the original day, not clamped by February
        assertEquals(9, monthly.hour)
        val daily = Instant.ofEpochMilli(Recurrence.nextFire(at, Repeat.DAILY, now, TLV)!!).atZone(TLV)
        assertEquals(LocalDate.of(2026, 3, 5), daily.toLocalDate())
        // Across the DST change (27.3.2026) the wall-clock time stays 09:00.
        val after = LocalDate.of(2026, 3, 28).atStartOfDay(TLV).toInstant().toEpochMilli()
        assertEquals(9, Instant.ofEpochMilli(Recurrence.nextFire(at, Repeat.DAILY, after, TLV)!!).atZone(TLV).hour)
    }

    @Test fun monthsDue() {
        val r = RecurringEntity(title = "שכר דירה", kind = TxKind.EXPENSE, amount = 500_000, category = "דיור", dayOfMonth = 10)
        assertEquals(emptyList<YearMonth>(), Recurrence.monthsDue(r, YearMonth.of(2026, 5), 9))
        assertEquals(listOf(YearMonth.of(2026, 5)), Recurrence.monthsDue(r, YearMonth.of(2026, 5), 10))
        val generatedFeb = r.copy(lastGeneratedMonth = 202602)
        assertEquals(listOf(YearMonth.of(2026, 3), YearMonth.of(2026, 4)), Recurrence.monthsDue(generatedFeb, YearMonth.of(2026, 5), 3))
        assertEquals(emptyList<YearMonth>(), Recurrence.monthsDue(r.copy(active = false), YearMonth.of(2026, 5), 20))
    }
}

class FinanceStatsTest {
    private fun tx(day: LocalDate, amount: Long, cat: String, kind: TxKind = TxKind.EXPENSE, area: Area = Area.PERSONAL) =
        TransactionEntity(kind = kind, amount = amount, category = cat, date = day.toEpochDay(), area = area)

    @Test fun summaryAndBudget() {
        val m = YearMonth.of(2026, 4)
        val txs = listOf(
            tx(m.atDay(1), 1_000_000, "משכורת", TxKind.INCOME),
            tx(m.atDay(2), 150_000, "מזון"), tx(m.atDay(20), 60_000, "מזון"),
            tx(m.atDay(5), 300_000, "דיור"),
            tx(m.minusMonths(1).atDay(5), 999_999, "מזון"), // other month
        )
        val s = FinanceStats.summary(m, txs, listOf(BudgetEntity("מזון", 200_000)))
        assertEquals(1_000_000, s.income)
        assertEquals(510_000, s.expenses)
        assertEquals(490_000, s.balance)
        val food = s.byCategory.first { it.category == "מזון" }
        assertEquals(210_000, food.total)
        assertTrue(food.overBudget)
        assertEquals(200_000 - 510_000L, s.remaining) // budget set: remaining is against the budget
        assertEquals(1, FinanceStats.summary(m, txs, emptyList(), Area.BUSINESS).let { if (it.expenses == 0L) 1 else 0 })
    }

    @Test fun unusualNeedsHistory() {
        val m = YearMonth.of(2026, 4)
        val hist = (1..3).flatMap { i -> listOf(tx(m.minusMonths(i.toLong()).atDay(3), 20_000, "בילוי"), tx(m.minusMonths(i.toLong()).atDay(15), 25_000, "בילוי")) }
        val big = tx(m.atDay(10), 90_000, "בילוי")
        val small = tx(m.atDay(11), 30_000, "בילוי")
        val u = FinanceStats.unusual(m, hist + big + small)
        assertEquals(listOf(big), u.map { it.tx })
        // A category with no history is never flagged.
        assertTrue(FinanceStats.unusual(m, listOf(tx(m.atDay(1), 900_000, "חדש"))).isEmpty())
    }

    @Test fun change() {
        assertEquals(50, FinanceStats.change(100, 150))
        assertEquals(-20, FinanceStats.change(100, 80))
        assertNull(FinanceStats.change(0, 80))
        assertEquals(1, FinanceStats.daysLeft(LocalDate.of(2026, 4, 30)))
    }
}

class AssistantTest {
    private val today = LocalDate.of(2026, 12, 20) // Sunday

    @Test fun hebrewWhen() {
        HebrewWhen.parse("להתקשר לרואה החשבון ביום חמישי בשעה 10", today).let {
            assertEquals(LocalDate.of(2026, 12, 24), it.date); assertEquals(LocalTime.of(10, 0), it.time); assertEquals("להתקשר לרואה החשבון", it.rest)
        }
        HebrewWhen.parse("מחר בשעה 9:30 להתקשר ללקוח", today).let {
            assertEquals(today.plusDays(1), it.date); assertEquals(LocalTime.of(9, 30), it.time); assertEquals("להתקשר ללקוח", it.rest)
        }
        assertEquals(today.plusDays(3), HebrewWhen.parse("בעוד 3 ימים לשלם", today).date)
        assertEquals(LocalDate.of(2027, 1, 5), HebrewWhen.parse("לחדש ביטוח ב־5.1", today).date)
        assertEquals(LocalTime.of(20, 0), HebrewWhen.parse("הערב לקנות חלב", today).time)
        // "ביום ראשון" on a Sunday means next week.
        assertEquals(today.plusWeeks(1), HebrewWhen.parse("ביום ראשון פגישה", today).date)
    }

    private fun snap(events: List<EventEntity> = emptyList(), tasks: List<TaskEntity> = emptyList(), txs: List<TransactionEntity> = emptyList()) = Snapshot(
        now = today.atTime(8, 0).atZone(TLV).toInstant(), zone = TLV, events = events, tasks = tasks, transactions = txs,
        budgets = emptyList(), recurring = emptyList(), orders = emptyList(), inventory = emptyList(), goals = emptyList(),
    )

    @Test fun preparesActionsWithoutExecuting() {
        val r = Assistant.respond("תוסיף משימה להתקשר לרואה החשבון מחר", snap())
        assertEquals(1, r.actions.size)
        val a = r.actions.single()
        assertEquals("create_task", a.type)
        assertEquals("להתקשר לרואה החשבון", a.payload["title"])
        assertEquals(today.plusDays(1).toString(), a.payload["date"])
        // Round trip through the stored payload format.
        assertEquals(a.payload, AssistantEngine.decode(AssistantEngine.encode(a.payload)))
    }

    @Test fun eventWarnsOnClash() {
        val start = today.plusDays(2).atTime(11, 0).atZone(TLV).toInstant().toEpochMilli()
        val existing = EventEntity(title = "רופא", startMillis = start + 30 * 60_000, endMillis = start + 90 * 60_000)
        val r = Assistant.respond("תקבע פגישה עם דני ביום שלישי בשעה 11", snap(events = listOf(existing)))
        assertEquals("create_event", r.actions.single().type)
        assertTrue(r.text.contains("רופא"))
    }

    @Test fun unknownFallsBackToHelp() {
        val r = Assistant.respond("מה מזג האוויר", snap())
        assertEquals("מה מזג האוויר", Assistant.normalize("מה מזג האוויר?"))
        assertFalse(r.understood)
        assertTrue(r.actions.isEmpty())
    }

    @Test fun insightsFromRealDataOnly() {
        assertTrue(Insights.build(snap()).isEmpty())
        val late = TaskEntity(title = "x", dueDate = today.minusDays(2).toEpochDay())
        assertTrue(Insights.build(snap(tasks = listOf(late))).any { it.text.contains("באיחור") })
    }

    @Test fun spokenPhrasing() {
        assertEquals("תוסיף משימה לקנות חלב מחר", Assistant.normalize("תוכל בבקשה לרשום לי משימה לקנות חלב מחר"))
        assertEquals("תוסיף משימה להתקשר לאבא", Assistant.normalize("תרשום לי משימה חדשה להתקשר לאבא"))
        assertEquals("תזכיר לי מחר להתקשר ללקוח", Assistant.normalize("תעשה לי תזכורת מחר להתקשר ללקוח"))
        assertEquals("תקבע פגישה עם דני מחר", Assistant.normalize("היי, תכניס לי פגישה עם דני מחר"))
        assertEquals("create_task", Assistant.respond("תרשום לי משימה לקנות חלב מחר", snap()).actions.single().type)
        assertEquals("create_reminder", Assistant.respond("תוסיף תזכורת מחר בשעה 9 להתקשר לרופא", snap()).actions.single().type)
    }
}

class JewishRemindersTest {
    private val jlm = Places.byId("jerusalem") ?: Places.DEFAULT
    private fun planner(israel: Boolean = true, prefs: JewishReminderPrefs = JewishReminderPrefs()) =
        JewishReminderPlanner(jlm, israel, ZmanimSettings(), prefs)

    @Test fun restWindowsPesach2026() {
        val from = LocalDate.of(2026, 3, 31)
        val il = planner(true).restWindows(from, 6)
        val ze = ZmanimEngine()
        val eng = JewishCalendarEngine(true)
        fun candle(d: LocalDate) = ze.day(jlm, d, eng.day(d))[ZmanKey.CANDLE_LIGHTING]!!.time!!
        // Israel: Wed night → Thu night (Yom Tov), Fri candles → Shabbat night.
        assertEquals(candle(LocalDate.of(2026, 4, 1)), il.first { it.first.atZone(TLV).toLocalDate() == LocalDate.of(2026, 4, 1) }.first)
        assertEquals(LocalDate.of(2026, 4, 2), il.first { it.first.atZone(TLV).toLocalDate() == LocalDate.of(2026, 4, 1) }.second.atZone(TLV).toLocalDate())
        assertTrue(il.any { it.first.atZone(TLV).toLocalDate() == LocalDate.of(2026, 4, 3) && it.second.atZone(TLV).toLocalDate() == LocalDate.of(2026, 4, 4) })
        // Diaspora: two days of Yom Tov run straight into Shabbat — one window Wed night → Shabbat night.
        val ny = JewishReminderPlanner(Places.byId("new_york")!!, false, ZmanimSettings(), JewishReminderPrefs()).restWindows(from, 6)
        val w = ny.first { it.first.atZone(ZoneId.of("America/New_York")).toLocalDate() == LocalDate.of(2026, 4, 1) }
        assertEquals(LocalDate.of(2026, 4, 4), w.second.atZone(ZoneId.of("America/New_York")).toLocalDate())
    }

    @Test fun candleAndHavdalahReminders() {
        val now = LocalDate.of(2026, 3, 26).atStartOfDay(TLV).toInstant()
        val plan = planner().plan(now, 3, emptyList())
        val candle = plan.first { it.key == "candle-2026-03-27" }
        val ze = ZmanimEngine()
        val eng = JewishCalendarEngine(true)
        val fri = LocalDate.of(2026, 3, 27)
        val lighting = ze.day(jlm, fri, eng.day(fri))[ZmanKey.CANDLE_LIGHTING]!!.displayTime(TLV)!!.toInstant()
        assertEquals(lighting.minusSeconds(30 * 60), candle.at)
        assertNotNull(plan.firstOrNull { it.key == "havdalah-2026-03-28" })
    }

    @Test fun yahrzeitOnShabbatRemindsBeforeCandles() {
        val sat = LocalDate.of(2026, 4, 11)
        val h = HebrewDate.of(sat)
        val p = PersonalDateEntity(id = 7, kind = PersonalDateKind.YAHRZEIT, name = "סבא", gregorianDate = 0, afterSunset = false,
            hebrewYear = h.year - 6, hebrewMonth = h.month, hebrewDay = h.day, remindDaysBefore = 0)
        val now = LocalDate.of(2026, 4, 5).atStartOfDay(TLV).toInstant()
        val r = planner().plan(now, 8, listOf(p)).first { it.key == "pd-7-${h.year}" }
        val fri = sat.minusDays(1)
        val lighting = ZmanimEngine().day(jlm, fri, JewishCalendarEngine(true).day(fri))[ZmanKey.CANDLE_LIGHTING]!!.time!!
        assertEquals(fri, r.at.atZone(TLV).toLocalDate())
        assertTrue(r.at <= lighting.minusSeconds(3600))
    }

    @Test fun shabbatQuietMovesOrDrops() {
        val start = Instant.parse("2026-03-27T15:00:00Z"); val end = Instant.parse("2026-03-28T17:00:00Z")
        val inside = start.plusSeconds(3600).toEpochMilli()
        val alarms = listOf(
            Alarm("rem-1-x", inside, "t", "", "c", null),
            Alarm("event-2", inside, "t", "", "c", null),
            Alarm("summary-x", inside, "t", "", "c", null),
            Alarm("j-havdalah", end.toEpochMilli(), "t", "", "c", null),
            Alarm("rem-3", start.minusSeconds(60).toEpochMilli(), "t", "", "c", null),
        )
        val out = ShabbatQuiet.apply(alarms, listOf(start to end))
        assertEquals(listOf("rem-1-x", "j-havdalah", "rem-3"), out.map { it.key })
        assertEquals(end.toEpochMilli(), out.first().at)
        assertEquals(end.toEpochMilli(), out[1].at)
    }
}
