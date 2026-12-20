package app.lifeos

import app.lifeos.domain.Assistant
import app.lifeos.domain.HebrewWhen
import app.lifeos.domain.Snapshot
import app.lifeos.domain.SpokenMoney
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The free on-device assistant with everyday Hebrew, as typed or as speech recognition writes it. */
class FreeAssistantTest {
    // Sunday 20.12.2026, 10:00 in Israel
    private val snap = Snapshot(Instant.parse("2026-12-20T08:00:00Z"), ZoneId.of("Asia/Jerusalem"),
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    private val today = LocalDate.of(2026, 12, 20)

    private fun one(text: String) = Assistant.respond(text, snap).actions.single()

    @Test fun spokenTimes() {
        assertEquals(LocalTime.of(20, 0), HebrewWhen.parse("פגישה בשמונה בערב", today).time)
        assertEquals(LocalTime.of(8, 30), HebrewWhen.parse("לצאת בשמונה וחצי בבוקר", today).time)
        assertEquals(LocalTime.of(17, 0), HebrewWhen.parse("להתקשר בחמש", today).time)
        assertEquals(LocalTime.of(10, 0), HebrewWhen.parse("תור ב-10 מחר", today).time)
        assertEquals(LocalTime.of(12, 0), HebrewWhen.parse("ארוחה בצהריים", today).time)
        assertEquals(LocalTime.of(11, 0), HebrewWhen.parse("לבדוק בעוד שעה", today, LocalTime.of(10, 0)).time)
        assertEquals(LocalDate.of(2026, 12, 22), HebrewWhen.parse("פגישה בשלישי", today).date)
        assertNull(HebrewWhen.parse("שילמתי ב-20 שקל", today).time) // money, not 20:00
    }

    @Test fun money() {
        assertEquals(5000L, SpokenMoney.find("הוצאתי 50 שקל על פיצה")!!.first)
        assertEquals(12050L, SpokenMoney.find("שילמתי ₪120.5 דלק")!!.first)
        assertEquals(20000L, SpokenMoney.find("קיבלתי 200 ש״ח")!!.first)
    }

    @Test fun expenseAndIncome() {
        val e = one("הוצאתי 50 שקל על פיצה")
        assertEquals("create_expense", e.type)
        assertEquals("5000", e.payload["amount"]); assertEquals("מזון", e.payload["category"]); assertEquals("פיצה", e.payload["note"])
        assertEquals("תחבורה", one("שילמתי 300 שקל על דלק אתמול").payload["category"])
        val i = one("קיבלתי 3000 שקל משכורת")
        assertEquals("create_income", i.type); assertEquals("משכורת", i.payload["category"])
        // "קניתי 2 חלב" is not an expense of ₪2
        assertTrue(Assistant.respond("קניתי 2 חלב", snap).actions.none { it.type == "create_expense" })
    }

    @Test fun shoppingList() {
        val a = one("תוסיף חלב, לחם וביצים לרשימת הקניות")
        assertEquals("add_to_list", a.type)
        assertEquals("חלב|לחם|ביצים", a.payload["items"])
        assertEquals("עגבניות", one("תוסיף עגבניות לקניות").payload["items"])
    }

    @Test fun eventsTasksAndChat() {
        assertEquals("create_event", one("תור לרופא שיניים מחר ב-10").type)
        assertEquals("create_event", one("פגישה עם דני בשלישי בשמונה בערב").type)
        val t = one("לשלם ארנונה ביום חמישי")
        assertEquals("create_task", t.type); assertEquals("2026-12-24", t.payload["date"])
        assertEquals("create_task", one("להחזיר את הספר לספרייה מחרתיים").type)
        assertTrue(Assistant.respond("תודה", snap).understood)
        assertTrue(Assistant.respond("בוקר טוב", snap).text.startsWith("בוקר טוב"))
        assertTrue(Assistant.respond("מה יש לי מחר", snap).text.contains("פנוי"))
        assertTrue(Assistant.respond("מה המשימות שלי", snap).text.contains("אין משימות"))
    }
}
