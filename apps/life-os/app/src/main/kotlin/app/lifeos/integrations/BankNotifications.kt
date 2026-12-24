package app.lifeos.integrations

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.lifeos.Routes
import app.lifeos.ai.AssistantEngine
import app.lifeos.data.ActionStatus
import app.lifeos.data.AiActionEntity
import app.lifeos.data.AiMessageEntity
import app.lifeos.data.ChatRole
import app.lifeos.data.TransactionEntity
import app.lifeos.data.TxKind
import app.lifeos.domain.BankNotice
import app.lifeos.domain.Money
import app.lifeos.lifeApp
import app.lifeos.notifications.Notifier
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Reads notifications on the phone only to spot card charges (bank apps, credit-card apps, bank SMS) and
 * records them as expenses: right away by default (with "ביטול" on the notification), or as a proposal to
 * approve when the user turned automatic recording off. Nothing leaves the phone.
 * Chat apps are ignored so personal messages are never read for this.
 */
class BankNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (n.packageName == packageName || n.packageName in CHAT_APPS || n.isOngoing) return
        if (!BankNotifications.enabled(this)) return
        val ex = n.notification.extras
        val text = listOfNotNull(
            ex.getCharSequence(Notification.EXTRA_TITLE), ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT),
        ).joinToString(" ").trim()
        if (text.isEmpty()) return
        val charge = BankNotice.parse(text) ?: return
        if (!BankNotifications.firstTime(this, text)) return
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(n.packageName, 0)).toString() }.getOrDefault(n.packageName)
        val c = lifeApp.container
        c.scope.launch {
            runCatching {
                if (BankNotifications.auto(this@BankNotificationListener)) BankNotifications.record(this@BankNotificationListener, c, charge, app)
                else BankNotifications.propose(this@BankNotificationListener, c, charge, app)
            }
        }
    }

    companion object {
        private val CHAT_APPS = setOf(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
            "com.facebook.orca", "com.instagram.android", "com.discord", "com.viber.voip", "com.google.android.gm",
        )
    }
}

object BankNotifications {
    private const val PREFS = "bank_notifications"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean("enabled", v).apply()
    /** Record charges straight into Finance (default) instead of asking first. */
    fun auto(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAuto(c: Context, v: Boolean) = prefs(c).edit().putBoolean("auto", v).apply()

    /** The bank's app and its SMS report the same charge in different words: same amount within this window = once. */
    internal const val SAME_CHARGE_MS = 15 * 60_000L

    internal fun isRepeat(recent: List<TransactionEntity>, agorot: Long, now: Long) =
        recent.any { it.kind == TxKind.EXPENSE && it.amount == agorot && now - it.createdAt in 0..SAME_CHARGE_MS }

    /** Saves the charge as an expense now; the notification says so and offers to undo it. */
    suspend fun record(context: Context, c: app.lifeos.AppContainer, charge: BankNotice.Charge, app: String) {
        val today = LocalDate.now().toEpochDay()
        val now = System.currentTimeMillis()
        if (isRepeat(c.db.finance().betweenNow(today - 1, today), charge.agorot, now)) return
        val where = charge.merchant.ifBlank { app }
        val id = c.db.finance().insert(TransactionEntity(kind = TxKind.EXPENSE, amount = charge.agorot, category = charge.category,
            date = today, note = where.take(80), createdAt = now))
        c.changed()
        val undo = PendingIntent.getBroadcast(context, id.toInt(), Intent(context, BankUndoReceiver::class.java).putExtra(BankUndoReceiver.EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        Notifier.show(context, key(id), "נרשמה הוצאה: ${Money.format(charge.agorot)}", "$where · ${charge.category}",
            Notifier.CH_EXPENSES, Routes.FINANCE, action = "ביטול" to undo)
    }

    fun key(txId: Long) = "bank-tx-$txId"

    /** False in the "lite" build, where the notification reader isn't part of the app at all. */
    fun available(c: Context): Boolean = runCatching {
        c.packageManager.getServiceInfo(ComponentName(c, BankNotificationListener::class.java), 0); true
    }.getOrDefault(false)

    /** True if the user granted notification access to LIFE OS in the system settings. */
    fun hasAccess(c: Context): Boolean {
        val flat = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty()
        val me = ComponentName(c, BankNotificationListener::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /** Banks often post the same notification twice (and SMS apps repost on update). */
    @Synchronized
    fun firstTime(c: Context, text: String): Boolean {
        val p = prefs(c)
        val recent = p.getString("recent", "").orEmpty().split('|').filter { it.isNotEmpty() }
        val h = text.hashCode().toString()
        if (h in recent) return false
        p.edit().putString("recent", (recent + h).takeLast(40).joinToString("|")).apply()
        return true
    }

    suspend fun propose(context: Context, c: app.lifeos.AppContainer, charge: BankNotice.Charge, app: String) {
        val amount = Money.format(charge.agorot)
        val where = charge.merchant.ifBlank { app }
        val ai = c.db.ai()
        val id = ai.insertMessage(AiMessageEntity(role = ChatRole.ASSISTANT, text = "זיהיתי חיוב בהתראה מ-$app: $amount ב$where. לרשום כהוצאה?"))
        ai.insertAction(AiActionEntity(
            messageId = id, type = "create_expense", status = ActionStatus.PENDING,
            summary = "הוצאה: $amount · ${charge.category} · $where",
            payload = AssistantEngine.encode(mapOf(
                "amount" to charge.agorot.toString(), "category" to charge.category, "note" to where, "date" to LocalDate.now().toString(),
            )),
        ))
        Notifier.show(context, "bank-${id}", "זוהתה הוצאה: $amount", "$where · לחצו כדי לאשר ולרשום בכספים", Notifier.CH_REMINDERS, Routes.ASSISTANT)
    }
}

/** "ביטול" on an automatically recorded expense: deletes it and clears the notification. */
class BankUndoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1)
        if (id <= 0) return
        NotificationManagerCompat.from(context).cancel(BankNotifications.key(id).hashCode())
        val c = context.lifeApp.container
        val done = goAsync()
        c.scope.launch {
            try {
                c.db.finance().get(id)?.let { c.db.finance().delete(it); c.changed() }
            } finally { done.finish() }
        }
    }

    companion object { const val EXTRA_ID = "tx_id" }
}
