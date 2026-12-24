package app.lifeos.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lifeos.MainActivity
import app.lifeos.R
import app.lifeos.data.OrderStatus
import app.lifeos.data.ReminderKind
import app.lifeos.data.TransactionEntity
import app.lifeos.domain.JewishReminderPlanner
import app.lifeos.domain.Money
import app.lifeos.domain.PlannedReminder
import app.lifeos.domain.Recurrence
import app.lifeos.lifeApp
import app.lifeos.ui.Fmt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object Notifier {
    const val CH_REMINDERS = "reminders"
    const val CH_JEWISH = "jewish"
    const val CH_SUMMARY = "summary"
    const val CH_BUBBLE = "bubble"
    const val CH_EXPENSES = "expenses"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REMINDERS, "תזכורות", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "משימות, אירועים, תשלומים ותזכורות אישיות"
        })
        nm.createNotificationChannel(NotificationChannel(CH_JEWISH, "שבת, חגים ותאריכים עבריים", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "הדלקת נרות, הבדלה, ערבי חג, צומות, ראש חודש, ימי הולדת ויארצייט"
        })
        nm.createNotificationChannel(NotificationChannel(CH_SUMMARY, "סיכום יומי", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_EXPENSES, "הוצאות שנרשמו מהבנק", NotificationManager.IMPORTANCE_LOW).apply {
            description = "הודעה שקטה על כל הוצאה שנרשמה אוטומטית מהתראה של הבנק, עם אפשרות לבטל"
        })
        nm.createNotificationChannel(NotificationChannel(CH_BUBBLE, "כפתור העוזר הצף", NotificationManager.IMPORTANCE_MIN).apply {
            description = "הודעה קבועה שאנדרואיד מחייב כל עוד הכפתור הצף פעיל"
            setShowBadge(false)
        })
    }

    fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun show(context: Context, key: String, title: String, text: String, channel: String, route: String?,
             action: Pair<String, PendingIntent>? = null) {
        if (!canNotify(context)) return
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) }
        }
        val pi = PendingIntent.getActivity(context, key.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(when (channel) { CH_SUMMARY -> NotificationCompat.PRIORITY_DEFAULT; CH_EXPENSES -> NotificationCompat.PRIORITY_LOW; else -> NotificationCompat.PRIORITY_HIGH })
            .apply { action?.let { (label, intent) -> addAction(0, label, intent) } }
            .build()
        try {
            NotificationManagerCompat.from(context).notify(key.hashCode(), n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call.
        }
    }
}

/** Everything that should fire in the next few days, from all modules. */
data class Alarm(val key: String, val at: Long, val title: String, val text: String, val channel: String, val route: String?)

/** Keeps notifications out of Shabbat and Yom Tov. */
object ShabbatQuiet {
    /**
     * Alarms inside a rest window move to its end (havdalah), except ones that would be pointless afterwards:
     * event reminders and the daily summary are dropped. Havdalah reminders sit exactly on the window end and stay.
     */
    fun apply(alarms: List<Alarm>, windows: List<Pair<Instant, Instant>>): List<Alarm> = alarms.mapNotNull { a ->
        val w = windows.firstOrNull { a.at >= it.first.toEpochMilli() && a.at < it.second.toEpochMilli() } ?: return@mapNotNull a
        if (a.key.startsWith("event-") || a.key.startsWith("summary-")) null else a.copy(at = w.second.toEpochMilli())
    }
}

object ReminderScheduler {
    private const val PREFS = "alarms"
    private const val HORIZON_DAYS = 8
    const val ACTION_FIRE = "app.lifeos.ALARM"

    /** Re-plans all alarms. Safe to call often: existing alarms are replaced, removed ones cancelled. */
    suspend fun reschedule(context: Context) {
        val alarms = plan(context)
        val am = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getStringSet("keys", emptySet()).orEmpty()
        val newKeys = alarms.map { it.key }.toSet()
        for (k in old - newKeys) am.cancel(pending(context, k, null))
        for (a in alarms) {
            val pi = pending(context, a.key, a)
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, a.at, pi)
            } else {
                am.setWindow(AlarmManager.RTC_WAKEUP, a.at, 60_000, pi)
            }
        }
        prefs.edit().putStringSet("keys", newKeys).apply()
    }

    private fun pending(context: Context, key: String, a: Alarm?): PendingIntent {
        val i = Intent(context, AlarmReceiver::class.java).setAction(ACTION_FIRE).setData(android.net.Uri.parse("lifeos://alarm/$key"))
        if (a != null) i.putExtra("key", a.key).putExtra("title", a.title).putExtra("text", a.text)
            .putExtra("channel", a.channel).putExtra("route", a.route)
        return PendingIntent.getBroadcast(context, key.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    suspend fun plan(context: Context): List<Alarm> {
        val c = context.lifeApp.container
        val db = c.db
        val s = c.settings.current()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val end = now + HORIZON_DAYS * 86_400_000L
        val today = LocalDate.now(zone)
        val out = ArrayList<Alarm>()

        for (r in db.reminders().activeNow()) {
            val at = Recurrence.nextFire(r.atMillis, r.repeat, now, zone) ?: continue
            if (at < end) out += Alarm("rem-${r.id}-$at", at, r.title, r.note.ifBlank { kindLabel(r.kind) }, Notifier.CH_REMINDERS, "reminders")
        }
        for (t in db.tasks().withRemindersFrom(now)) {
            val at = t.remindAt ?: continue
            if (at < end) out += Alarm("task-${t.id}", at, "משימה: ${t.title}", t.notes.ifBlank { "הגיע הזמן" }, Notifier.CH_REMINDERS, "tasks")
        }
        for (e in db.events().withRemindersFrom(now)) {
            val at = e.startMillis - (e.reminderMinutes ?: continue) * 60_000L
            if (at in now until end) {
                val whenText = if (e.allDay) "היום" else "ב־${Fmt.time(e.startMillis, zone)}"
                out += Alarm("event-${e.id}", at, e.title, listOf(whenText, e.location).filter { it.isNotBlank() }.joinToString(" · "), Notifier.CH_REMINDERS, "calendar")
            }
        }
        for (r in db.finance().activeRecurring().filter { it.remind }) {
            for (offset in 0..HORIZON_DAYS) {
                val chargeDay = today.plusDays(offset.toLong())
                if (chargeDay.dayOfMonth != r.dayOfMonth) continue
                val at = ZonedDateTime.of(chargeDay.minusDays(1), LocalTime.of(9, 0), zone).toInstant().toEpochMilli()
                if (at in now until end) out += Alarm("pay-${r.id}-$chargeDay", at, "מחר: ${r.title}", "${if (r.kind.name == "EXPENSE") "חיוב" else "הכנסה"} של ${Money.format(r.amount)}", Notifier.CH_REMINDERS, "finance")
            }
        }
        for (d in db.documents().allNow()) {
            val exp = d.expiryDate?.let { LocalDate.ofEpochDay(it) } ?: continue
            for ((days, label) in listOf(30 to "בעוד 30 יום", 7 to "בעוד שבוע", 0 to "היום")) {
                val at = ZonedDateTime.of(exp.minusDays(days.toLong()), LocalTime.of(9, 0), zone).toInstant().toEpochMilli()
                if (at in now until end) out += Alarm("doc-${d.id}-$days", at, "תוקף המסמך \"${d.title}\" פג $label", Fmt.short(exp), Notifier.CH_REMINDERS, "documents")
            }
        }
        for (o in db.business().ordersNow()) {
            if (o.status != OrderStatus.OPEN && o.status != OrderStatus.IN_PROGRESS) continue
            val due = o.dueDate?.let { LocalDate.ofEpochDay(it) } ?: continue
            val at = ZonedDateTime.of(due.minusDays(1), LocalTime.of(9, 0), zone).toInstant().toEpochMilli()
            if (at in now until end) out += Alarm("order-${o.id}", at, "הזמנה לאספקה מחר", o.title, Notifier.CH_REMINDERS, "business")
        }
        if (s.dailySummary) for (offset in 0..1) {
            val at = ZonedDateTime.of(today.plusDays(offset.toLong()), LocalTime.of(21, 0), zone).toInstant().toEpochMilli()
            if (at > now) out += Alarm("summary-${today.plusDays(offset.toLong())}", at, "סיכום היום מוכן", "מה הושלם, מה נשאר ומה חשוב למחר", Notifier.CH_SUMMARY, "summary")
        }
        val planner = JewishReminderPlanner(s.place, s.inIsrael, s.zmanim, s.jewishReminders, s.adarYahrzeitInAdar2)
        planner.plan(Instant.ofEpochMilli(now), HORIZON_DAYS, db.personalDates().allNow()).forEach { p: PlannedReminder ->
            out += Alarm("j-${p.key}", p.at.toEpochMilli(), p.title, p.text, Notifier.CH_JEWISH, "jewish")
        }
        val result = if (s.shabbatQuiet) ShabbatQuiet.apply(out, planner.restWindows(today, HORIZON_DAYS)) else out
        return result.sortedBy { it.at }
    }

    private fun kindLabel(k: ReminderKind) = when (k) {
        ReminderKind.GENERAL -> "תזכורת"; ReminderKind.TASK -> "משימה"; ReminderKind.EVENT -> "אירוע"
        ReminderKind.PAYMENT -> "תשלום"; ReminderKind.BUSINESS -> "עסק"; ReminderKind.DOCUMENT -> "מסמך"
    }

    /** Ask for a background re-plan (debounced by WorkManager). */
    fun request(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "reschedule", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<MaintenanceWorker>().build(),
        )
    }

    fun ensurePeriodic(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "maintenance", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MaintenanceWorker>(12, TimeUnit.HOURS).build(),
        )
    }
}

/** Generates due recurring transactions and re-plans alarms. */
class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        FinanceMaintenance.generateRecurring(applicationContext)
        ReminderScheduler.reschedule(applicationContext)
        return Result.success()
    }
}

object FinanceMaintenance {
    suspend fun generateRecurring(context: Context) {
        val dao = context.lifeApp.container.db.finance()
        val today = LocalDate.now()
        val current = YearMonth.from(today)
        for (r in dao.activeRecurring()) {
            val months = Recurrence.monthsDue(r, current, today.dayOfMonth)
            if (months.isEmpty()) continue
            for (m in months) {
                dao.insert(
                    TransactionEntity(
                        kind = r.kind, amount = r.amount, category = r.category,
                        date = m.atDay(minOf(r.dayOfMonth, m.lengthOfMonth())).toEpochDay(),
                        note = r.title, area = r.area, recurringId = r.id,
                    ),
                )
            }
            dao.updateRecurring(r.copy(lastGeneratedMonth = Recurrence.yyyymm(months.last())))
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        Notifier.show(
            context, key, intent.getStringExtra("title").orEmpty(), intent.getStringExtra("text").orEmpty(),
            intent.getStringExtra("channel") ?: Notifier.CH_REMINDERS, intent.getStringExtra("route"),
        )
        // Plan the next occurrence of repeating reminders and roll the window forward.
        ReminderScheduler.request(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    private val actions = setOf(
        Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in actions) return
        ReminderScheduler.request(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            app.lifeos.overlay.Overlay.syncAsync(context)
        }
    }
}
