package app.lifeos

import app.lifeos.ai.AssistantEngine
import app.lifeos.domain.BankNotice
import app.lifeos.domain.Snapshot
import app.lifeos.integrations.ContactBirthdays
import app.lifeos.integrations.Apps
import app.lifeos.security.Backup
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ConnectionsTest {
    @Test fun bankCharges() {
        val a = BankNotice.parse("בוצעה עסקה בכרטיס המסתיים ב-1234 בסך 125.90 ש\"ח בבית העסק שופרסל דיל")!!
        assertEquals(12590L, a.agorot); assertEquals("שופרסל דיל", a.merchant); assertEquals("מזון", a.category)
        val b = BankNotice.parse("חיוב בסך ₪1,250.00 אצל פז דלק, בתאריך 20/12")!!
        assertEquals(125000L, b.agorot); assertEquals("פז דלק", b.merchant); assertEquals("תחבורה", b.category)
        assertEquals(4500L, BankNotice.parse("אושרה עסקה בסכום 45 ₪")!!.agorot)
        // Not charges
        assertNull(BankNotice.parse("זיכוי בסך 300 ש\"ח לחשבונך"))
        assertNull(BankNotice.parse("קוד אימות לעסקה: 482913"))
        assertNull(BankNotice.parse("היתרה בחשבון: 5,000 ש\"ח"))
        assertNull(BankNotice.parse("מה קורה? נפגשים מחר"))
        assertNull(BankNotice.parse("העסקה בסך 200 ש\"ח נדחתה"))
    }

    @Test fun backupRoundTrip() {
        val data = "שלום LIFE OS".toByteArray()
        val enc = Backup.encrypt(data, "secret1".toCharArray())
        assertArrayEquals(data, Backup.decrypt(enc, "secret1".toCharArray()))
        assertThrows(Backup.WrongPassword::class.java) { Backup.decrypt(enc, "wrong!!".toCharArray()) }
        assertThrows(Backup.NotABackup::class.java) { Backup.decrypt("hello".toByteArray(), "secret1".toCharArray()) }
        assertFalse(enc.copyOfRange(43, enc.size).toString(Charsets.UTF_8).contains("LIFE OS")) // ciphertext, not plain
        assertTrue(Backup.safeName("db/lifeos.db")); assertTrue(Backup.safeName("documents/receipt.pdf"))
        assertFalse(Backup.safeName("../shared_prefs/x.xml")); assertFalse(Backup.safeName("documents/../../x"))
        assertFalse(Backup.safeName("/data/x")); assertFalse(Backup.safeName("shared_prefs/secure_keys.xml"))
    }

    @Test fun contactBirthdays() {
        assertEquals(LocalDate.of(1990, 5, 3), ContactBirthdays.parse("1990-05-03"))
        assertEquals(LocalDate.of(1985, 12, 1), ContactBirthdays.parse("1985-12-01T00:00:00Z"))
        assertEquals(LocalDate.of(1985, 12, 1), ContactBirthdays.parse("1.12.1985"))
        assertNull(ContactBirthdays.parse("--05-03"))
        assertNull(ContactBirthdays.parse(""))
    }

    @Test fun whatsappNumbers() {
        assertEquals("972501234567", Apps.waNumber("050-123-4567"))
        assertEquals("972501234567", Apps.waNumber("+972 50 123 4567"))
    }

    @Test fun sharedMessageBecomesTask() {
        val snap = Snapshot(Instant.parse("2026-12-20T08:00:00Z"), ZoneId.of("Asia/Jerusalem"),
            emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        val r = AssistantEngine.fromShared("אל תשכח להביא את המסמכים מחר\nתודה!", snap)
        val a = r.actions.single()
        assertEquals("create_task", a.type)
        assertEquals("2026-12-21", a.payload["date"])
        assertNotNull(a.payload["title"])
    }
}
