package app.lifeos.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lifeos.Routes
import app.lifeos.data.AppSettings
import app.lifeos.data.CalendarMode
import app.lifeos.data.OrderStatus
import app.lifeos.data.Priority
import app.lifeos.data.SnapshotSource
import app.lifeos.domain.FinanceStats
import app.lifeos.domain.InsightLevel
import app.lifeos.domain.Insights
import app.lifeos.domain.Money
import app.lifeos.domain.Snapshot
import app.lifeos.jewish.HebrewFormat
import app.lifeos.jewish.HolidayCategory
import app.lifeos.jewish.JewishUi
import app.lifeos.jewish.ZmanKey
import app.lifeos.jewish.ZmanimEngine
import app.lifeos.tasks.toggle
import app.lifeos.ui.Fmt
import app.lifeos.ui.LifeCard
import app.lifeos.ui.LocalExtra
import app.lifeos.ui.NumberStyle
import app.lifeos.ui.Pill
import app.lifeos.ui.Progress
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Stat
import app.lifeos.ui.appSettings
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.ltr
import app.lifeos.ui.write
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

@Composable
fun DashboardScreen(open: (String) -> Unit) {
    val s = appSettings() ?: return
    val c = container()
    val snap by collect(initial = null as Snapshot?) { SnapshotSource.flow(this) }
    ScreenScaffold("LIFE OS", actions = {
        IconButton(onClick = { open(Routes.ASSISTANT) }) { Icon(Icons.Default.AutoAwesome, contentDescription = "העוזר", tint = MaterialTheme.colorScheme.secondary) }
    }) { pad ->
        ScrollColumn(pad) {
            Greeting(s)
            JewishCard(s) { open(Routes.ZMANIM) }
            val sn = snap ?: return@ScrollColumn
            Insights(sn)
            Today(sn, open) { t -> c.write { db.tasks().update(toggle(t)) } }
            MoneyCard(sn) { open(Routes.FINANCE) }
            BusinessCard(sn) { open(Routes.BUSINESS) }
            GoalsCard(sn) { open(Routes.GOALS) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickLink("סיכום היום", Modifier.weight(1f)) { open(Routes.SUMMARY) }
                QuickLink("קניות וסידורים", Modifier.weight(1f)) { open(Routes.LISTS) }
                QuickLink("תזכורות", Modifier.weight(1f)) { open(Routes.REMINDERS) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Greeting(s: AppSettings) {
    val h = LocalTime.now().hour
    val hello = when (h) { in 5..11 -> "בוקר טוב"; in 12..16 -> "צהריים טובים"; in 17..20 -> "ערב טוב"; else -> "לילה טוב" }
    val today = LocalDate.now()
    Column {
        Text(if (s.userName.isNotBlank()) "$hello, ${s.userName}" else hello, style = MaterialTheme.typography.headlineMedium)
        val heb = HebrewFormat.full(JewishUi.hebrewToday(s))
        Text(
            when (s.calendarMode) {
                CalendarMode.GREGORIAN -> Fmt.long(today)
                CalendarMode.HEBREW -> "יום ${Fmt.dayName(today.dayOfWeek)}, $heb"
                CalendarMode.COMBINED -> "${Fmt.long(today)} · $heb"
            },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun JewishCard(s: AppSettings, onClick: () -> Unit) {
    val x = LocalExtra.current
    val today = LocalDate.now(s.place.zone)
    val engine = remember(s.inIsrael) { JewishUi.engine(s) }
    val day = remember(today, s.inIsrael) { engine.day(today) }
    val events = JewishUi.visible(day, s).filter { it.category != HolidayCategory.SPECIAL_SHABBAT }
    // This week's Shabbat (or today's) for the parsha and times.
    val shabbat = remember(today) { (0L..6L).map { today.plusDays(it) }.first { it.dayOfWeek == java.time.DayOfWeek.SATURDAY } }
    val parsha = remember(shabbat, s.inIsrael) { engine.day(shabbat).parsha }
    val ze = remember(s.zmanim) { ZmanimEngine(s.zmanim) }
    val tonight = if (day.restDayTonight) ze.day(s.place, today, day)[ZmanKey.CANDLE_LIGHTING]?.displayTime(s.place.zone) else null
    val outTonight = if (day.havdalahTonight) ze.day(s.place, today, day)[ZmanKey.HAVDALAH]?.displayTime(s.place.zone) else null
    val friday = shabbat.minusDays(1)
    val fridayCandles = if (tonight == null && !today.isAfter(friday)) ze.day(s.place, friday, engine.day(friday))[ZmanKey.CANDLE_LIGHTING]?.displayTime(s.place.zone) else null

    Box(
        Modifier.fillMaxWidth().background(
            Brush.linearGradient(listOf(Color(0xFF1C2B4A), Color(0xFF2A3E66))), RoundedCornerShape(24.dp),
        ).clickable(onClick = onClick).padding(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(HebrewFormat.full(JewishUi.hebrewToday(s)), style = MaterialTheme.typography.titleLarge, color = Color.White)
            if (events.isNotEmpty() || (s.showOmer && day.omer != null)) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                events.forEach { Pill(it.title, Color(0xFFD9B65C)) }
                if (s.showOmer) day.omer?.let { Pill("$it לעומר", Color(0xFFD9B65C)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (s.showParsha && parsha != null) Column {
                    Text("פרשת השבוע", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    Text(parsha, style = MaterialTheme.typography.titleMedium, color = Color.White)
                }
                val candle = tonight ?: fridayCandles
                if (candle != null) Column {
                    Text(if (tonight != null) "הדלקת נרות הערב" else "הדלקת נרות ביום שישי", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    Text(ltr(Fmt.time(candle.toLocalTime())), style = MaterialTheme.typography.titleMedium.merge(NumberStyle), color = Color(0xFFD9B65C))
                }
                if (outTonight != null) Column {
                    Text(if (today.dayOfWeek == java.time.DayOfWeek.SATURDAY) "צאת השבת" else "צאת החג", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    Text(ltr(Fmt.time(outTonight.toLocalTime())), style = MaterialTheme.typography.titleMedium.merge(NumberStyle), color = Color(0xFFD9B65C))
                }
            }
            Text("${s.place.name} · זמני היום ›", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun Insights(s: Snapshot) {
    val x = LocalExtra.current
    val list = remember(s) { Insights.build(s) }
    if (list.isEmpty()) return
    LifeCard {
        list.take(4).forEach { i ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 7.dp).size(8.dp).background(
                    when (i.level) { InsightLevel.WARNING -> x.gold; InsightLevel.POSITIVE -> x.income; InsightLevel.INFO -> MaterialTheme.colorScheme.primary }, CircleShape))
                Text(i.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Today(s: Snapshot, open: (String) -> Unit, onToggle: (app.lifeos.data.TaskEntity) -> Unit) {
    val today = s.today
    val from = today.atStartOfDay(s.zone).toInstant().toEpochMilli()
    val to = today.plusDays(1).atStartOfDay(s.zone).toInstant().toEpochMilli()
    val events = s.events.filter { it.startMillis < to && it.endMillis > from }.sortedBy { it.startMillis }
    val tasks = s.tasks.filter { !it.done && it.dueDate != null && it.dueDate <= today.toEpochDay() }
        .sortedWith(compareByDescending<app.lifeos.data.TaskEntity> { it.priority }.thenBy { it.dueMinutes ?: 9999 })
    SectionTitle("היום", action = "ללוח", onAction = { open(Routes.CALENDAR) })
    LifeCard {
        if (events.isEmpty() && tasks.isEmpty()) Text("אין אירועים או משימות להיום.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        events.forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                Box(Modifier.width(4.dp).height(32.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                Text(if (e.allDay) "כל היום" else ltr(Fmt.time(e.startMillis, s.zone)), style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        tasks.take(8).forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = false, onCheckedChange = { onToggle(t) })
                Text(t.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (t.dueDate!! < today.toEpochDay()) Pill("באיחור", MaterialTheme.colorScheme.error)
                else if (t.priority == Priority.HIGH) Pill("דחוף", MaterialTheme.colorScheme.error)
            }
        }
        if (tasks.size > 8) Text("ועוד ${tasks.size - 8} משימות", color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { open(Routes.TASKS) })
    }
}

@Composable
private fun MoneyCard(s: Snapshot, onClick: () -> Unit) {
    val x = LocalExtra.current
    val sum = remember(s) { FinanceStats.summary(YearMonth.from(s.today), s.transactions, s.budgets) }
    if (sum.income == 0L && sum.expenses == 0L && sum.totalBudget == 0L) return
    SectionTitle("כספים החודש", action = "לכספים", onAction = onClick)
    LifeCard(onClick = onClick) {
        Row {
            Stat("הוצאות", Money.format(sum.expenses), Modifier.weight(1f), x.expense)
            Stat("הכנסות", Money.format(sum.income), Modifier.weight(1f), x.income)
            Stat("נשאר", Money.format(sum.remaining), Modifier.weight(1f), if (sum.remaining >= 0) MaterialTheme.colorScheme.onSurface else x.expense)
        }
        if (sum.totalBudget > 0) {
            val use = sum.expenses.toFloat() / sum.totalBudget
            Progress(use, color = if (use > 1f) x.expense else if (use > 0.85f) x.gold else MaterialTheme.colorScheme.primary)
            Text("${(use * 100).toInt()}% מהתקציב", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BusinessCard(s: Snapshot, onClick: () -> Unit) {
    if (s.orders.isEmpty() && s.inventory.isEmpty()) return
    val today = s.today.toEpochDay()
    val open = s.orders.filter { it.status == OrderStatus.OPEN || it.status == OrderStatus.IN_PROGRESS || it.status == OrderStatus.SHIPPED }
    val late = open.count { it.dueDate != null && it.dueDate < today }
    val low = s.inventory.count { it.minQuantity > 0 && it.quantity <= it.minQuantity }
    val unpaid = s.orders.filter { !it.paid && it.status != OrderStatus.CANCELLED }.sumOf { it.amount }
    SectionTitle("העסק", action = "לעסק", onAction = onClick)
    LifeCard(onClick = onClick) {
        Row {
            Stat("הזמנות פתוחות", open.size.toString(), Modifier.weight(1f))
            Stat("באיחור", late.toString(), Modifier.weight(1f), if (late > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Stat("מלאי נמוך", low.toString(), Modifier.weight(1f), if (low > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        if (unpaid > 0) Text("ממתין לתשלום: ${ltr(Money.format(unpaid))}", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun GoalsCard(s: Snapshot, onClick: () -> Unit) {
    if (s.goals.isEmpty()) return
    SectionTitle("יעדים", action = "ליעדים", onAction = onClick)
    LifeCard(onClick = onClick) {
        s.goals.sortedBy { it.dueDate ?: Long.MAX_VALUE }.take(3).forEach { g ->
            val p = if (g.target > 0) (g.current / g.target).toFloat() else 0f
            Row { Text(g.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text("${(p * 100).toInt().coerceAtMost(100)}%", style = MaterialTheme.typography.bodyMedium.merge(NumberStyle)) }
            Progress(p)
        }
    }
}

@Composable
private fun QuickLink(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
