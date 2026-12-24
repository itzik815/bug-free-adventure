package app.lifeos

import app.lifeos.data.TransactionEntity
import app.lifeos.data.TxKind
import app.lifeos.integrations.BankNotifications
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BankAutoRecordTest {
    private val now = 1_800_000_000_000L
    private fun tx(amount: Long, minutesAgo: Long, kind: TxKind = TxKind.EXPENSE) =
        TransactionEntity(kind = kind, amount = amount, category = "מזון", date = 0, createdAt = now - minutesAgo * 60_000)

    @Test fun sameChargeFromAppAndSmsIsRecordedOnce() {
        assertTrue(BankNotifications.isRepeat(listOf(tx(4600, 2)), 4600, now))
    }

    @Test fun differentOrLaterChargesAreRecorded() {
        assertFalse(BankNotifications.isRepeat(listOf(tx(4600, 2)), 4700, now))       // other amount
        assertFalse(BankNotifications.isRepeat(listOf(tx(4600, 40)), 4600, now))      // same coffee again later
        assertFalse(BankNotifications.isRepeat(listOf(tx(4600, 2, TxKind.INCOME)), 4600, now))
        assertFalse(BankNotifications.isRepeat(emptyList(), 4600, now))
    }
}
