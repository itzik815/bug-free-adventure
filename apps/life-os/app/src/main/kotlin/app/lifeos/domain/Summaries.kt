package app.lifeos.domain

import app.lifeos.data.Area
import app.lifeos.data.OrderStatus
import app.lifeos.data.TaskEntity
import app.lifeos.data.TxKind
import java.time.Instant
import java.time.LocalDate

data class DailySummary(
    val date: LocalDate,
    val completed: List<TaskEntity>,
    val stillOpen: List<TaskEntity>,
    val spent: Long,
    val earned: Long,
    val eventsCount: Int,
    val tomorrow: List<String>,
)

data class WeeklySummary(
    val from: LocalDate,
    val to: LocalDate,
    val completed: Int,
    val created: Int,
    val missed: List<TaskEntity>,
    val income: Long,
    val expenses: Long,
    val businessIncome: Long,
    val ordersClosed: Int,
    val ordersOpen: Int,
    val goalsProgress: List<Pair<String, Int>>,
    val recommendations: List<String>,
)

object Summaries {
    private fun epochDay(ms: Long, s: Snapshot) = Instant.ofEpochMilli(ms).atZone(s.zone).toLocalDate().toEpochDay()

    fun daily(day: LocalDate, s: Snapshot): DailySummary {
        val d = day.toEpochDay()
        val completed = s.tasks.filter { it.done && it.doneAt != null && epochDay(it.doneAt, s) == d }
        val open = s.tasks.filter { !it.done && it.dueDate != null && it.dueDate <= d }
        val tx = s.transactions.filter { it.date == d }
        val from = day.atStartOfDay(s.zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(s.zone).toInstant().toEpochMilli()
        val tomorrowTasks = s.tasks.filter { !it.done && it.dueDate == d + 1 }.sortedByDescending { it.priority }.map { it.title }
        val tomorrowEvents = s.events.filter { it.startMillis in to until to + 86_400_000 }.sortedBy { it.startMillis }.map { it.title }
        return DailySummary(
            day, completed, open,
            tx.filter { it.kind == TxKind.EXPENSE }.sumOf { it.amount },
            tx.filter { it.kind == TxKind.INCOME }.sumOf { it.amount },
            s.events.count { it.endMillis > from && it.startMillis < to },
            (tomorrowEvents + tomorrowTasks).take(6),
        )
    }

    fun weekly(endInclusive: LocalDate, s: Snapshot): WeeklySummary {
        val from = endInclusive.minusDays(6)
        val range = from.toEpochDay()..endInclusive.toEpochDay()
        val completed = s.tasks.count { it.done && it.doneAt != null && epochDay(it.doneAt, s) in range }
        val created = s.tasks.count { epochDay(it.createdAt, s) in range }
        val missed = s.tasks.filter { !it.done && it.dueDate != null && it.dueDate in range }
        val tx = s.transactions.filter { it.date in range }
        val income = tx.filter { it.kind == TxKind.INCOME }.sumOf { it.amount }
        val expenses = tx.filter { it.kind == TxKind.EXPENSE }.sumOf { it.amount }
        val bizIncome = tx.filter { it.kind == TxKind.INCOME && it.area == Area.BUSINESS }.sumOf { it.amount }
        val closed = s.orders.count { it.closedAt != null && epochDay(it.closedAt, s) in range }
        val open = s.orders.count { it.status == OrderStatus.OPEN || it.status == OrderStatus.IN_PROGRESS }
        val goals = s.goals.map { it.title to if (it.target > 0) (it.current / it.target * 100).toInt().coerceIn(0, 100) else 0 }
        val recs = ArrayList<String>()
        if (missed.isNotEmpty()) recs += "לשבץ מחדש ${missed.size} משימות שלא הושלמו"
        if (expenses > income && income > 0) recs += "ההוצאות השבוע עלו על ההכנסות. כדאי לבדוק את הקטגוריות הגדולות"
        if (completed < created / 2 && created > 4) recs += "נוספו יותר משימות ממה שהושלמו. כדאי לבחור 3 עיקריות לשבוע הבא"
        if (open > 0) recs += "לקדם $open הזמנות פתוחות"
        recs += Insights.build(s).filter { it.level == InsightLevel.WARNING }.map { it.text }.take(2)
        return WeeklySummary(from, endInclusive, completed, created, missed, income, expenses, bizIncome, closed, open, goals, recs.distinct())
    }
}
