package app.lifeos.domain

import app.lifeos.data.OrderStatus
import app.lifeos.data.Priority
import java.time.Instant
import java.time.YearMonth

enum class InsightLevel { INFO, WARNING, POSITIVE }

data class Insight(val text: String, val level: InsightLevel)

/** Rule-based recommendations for the dashboard. Every one is derived from real data. */
object Insights {
    fun build(s: Snapshot): List<Insight> {
        val out = ArrayList<Insight>()
        val today = s.today.toEpochDay()
        val overdue = s.tasks.count { !it.done && it.dueDate != null && it.dueDate < today }
        if (overdue > 0) out += Insight("יש $overdue משימות באיחור. כדאי לקבוע להן מועד חדש או לסגור אותן.", InsightLevel.WARNING)

        val dayStart = s.today.atStartOfDay(s.zone).toInstant().toEpochMilli()
        val dayEnd = s.today.plusDays(1).atStartOfDay(s.zone).toInstant().toEpochMilli()
        val blocks = s.events.filter { !it.allDay && it.endMillis > dayStart && it.startMillis < dayEnd }
            .map { TimeBlock("e${it.id}", it.title, it.startMillis, it.endMillis) }
        Conflicts.find(blocks).firstOrNull()?.let {
            out += Insight("התנגשות היום: \"${it.a.title}\" ו\"${it.b.title}\" חופפים.", InsightLevel.WARNING)
        }
        val busyMinutes = blocks.sumOf { (minOf(it.end, dayEnd) - maxOf(it.start, dayStart)) / 60_000 }
        val dueToday = s.tasks.count { !it.done && it.dueDate == today }
        if (busyMinutes > 8 * 60 || (busyMinutes > 5 * 60 && dueToday > 5)) out += Insight("יום עמוס: ${busyMinutes / 60} שעות של אירועים ו־$dueToday משימות. שקול להעביר משימות פחות דחופות למחר.", InsightLevel.WARNING)

        val m = YearMonth.from(s.today)
        val sum = FinanceStats.summary(m, s.transactions, s.budgets)
        sum.byCategory.filter { it.overBudget }.take(2).forEach {
            out += Insight("חריגה מהתקציב ב${it.category}: ${Money.format(it.total)} מתוך ${Money.format(it.budget ?: 0)}.", InsightLevel.WARNING)
        }
        sum.byCategory.filter { !it.overBudget && it.usage >= 0.85f }.take(1).forEach {
            out += Insight("${it.category}: נוצלו ${(it.usage * 100).toInt()}% מהתקציב החודשי.", InsightLevel.INFO)
        }
        FinanceStats.unusual(m, s.transactions).firstOrNull()?.let {
            out += Insight("הוצאה חריגה: ${Money.format(it.tx.amount)} ב${it.tx.category} (בדרך כלל כ־${Money.format(it.typical)}).", InsightLevel.INFO)
        }
        if (sum.totalBudget > 0 && sum.remaining > 0) {
            val perDay = sum.remaining / FinanceStats.daysLeft(s.today)
            out += Insight("נשארו ${Money.format(sum.remaining)} בתקציב החודש, כ־${Money.format(perDay)} ליום.", InsightLevel.POSITIVE)
        }
        val late = s.orders.count { (it.status == OrderStatus.OPEN || it.status == OrderStatus.IN_PROGRESS) && it.dueDate != null && it.dueDate < today }
        if (late > 0) out += Insight("$late הזמנות עברו את מועד האספקה.", InsightLevel.WARNING)
        val low = s.inventory.filter { it.quantity <= it.minQuantity && it.minQuantity > 0 }
        if (low.isNotEmpty()) out += Insight("מלאי נמוך: ${low.take(3).joinToString { it.name }}.", InsightLevel.WARNING)
        val urgentUndated = s.tasks.count { !it.done && it.priority == Priority.HIGH && it.dueDate == null }
        if (urgentUndated > 0) out += Insight("$urgentUndated משימות דחופות בלי תאריך. כדאי לשבץ אותן ביומן.", InsightLevel.INFO)
        s.goals.filter { it.dueDate != null && it.target > 0 }.forEach { g ->
            val created = Instant.ofEpochMilli(g.createdAt).atZone(s.zone).toLocalDate().toEpochDay()
            val total = (g.dueDate!! - created).coerceAtLeast(1)
            val elapsed = (today - created).coerceIn(0, total)
            val expected = elapsed.toDouble() / total
            val actual = g.current / g.target
            if (expected > 0.3 && actual < expected - 0.2) out += Insight("המטרה \"${g.title}\" מאחורי הקצב: ${(actual * 100).toInt()}% כשעברו ${(expected * 100).toInt()}% מהזמן.", InsightLevel.INFO)
        }
        return out
    }
}
