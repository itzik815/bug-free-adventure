package app.lifeos.domain

import app.lifeos.data.Area
import app.lifeos.data.BudgetEntity
import app.lifeos.data.TransactionEntity
import app.lifeos.data.TxKind
import java.time.LocalDate
import java.time.YearMonth

data class CategoryTotal(val category: String, val total: Long, val budget: Long?) {
    val overBudget: Boolean get() = budget != null && total > budget
    val usage: Float get() = if (budget == null || budget == 0L) 0f else total.toFloat() / budget
}

data class MonthSummary(
    val month: YearMonth,
    val income: Long,
    val expenses: Long,
    val byCategory: List<CategoryTotal>,
    val totalBudget: Long,
) {
    val balance: Long get() = income - expenses
    /** What is left of the monthly budget (or of income when no budget is set). */
    val remaining: Long get() = (if (totalBudget > 0) totalBudget else income) - expenses
}

data class Unusual(val tx: TransactionEntity, val typical: Long)

object FinanceStats {
    fun monthRange(m: YearMonth): Pair<Long, Long> = m.atDay(1).toEpochDay() to m.atEndOfMonth().toEpochDay()

    fun summary(month: YearMonth, txs: List<TransactionEntity>, budgets: List<BudgetEntity>, area: Area? = null): MonthSummary {
        val (from, to) = monthRange(month)
        val inMonth = txs.filter { it.date in from..to && (area == null || it.area == area) }
        val budgetMap = budgets.associate { it.category to it.monthlyAmount }
        val expenses = inMonth.filter { it.kind == TxKind.EXPENSE }
        val byCat = expenses.groupBy { it.category }.map { (c, l) -> CategoryTotal(c, l.sumOf { it.amount }, budgetMap[c]) }
            .plus(budgetMap.keys.filter { k -> expenses.none { it.category == k } }.map { CategoryTotal(it, 0, budgetMap[it]) })
            .sortedByDescending { it.total }
        return MonthSummary(
            month = month,
            income = inMonth.filter { it.kind == TxKind.INCOME }.sumOf { it.amount },
            expenses = expenses.sumOf { it.amount },
            byCategory = byCat,
            totalBudget = if (area == Area.BUSINESS) 0 else budgets.sumOf { it.monthlyAmount },
        )
    }

    /**
     * Expenses in [month] that are much larger than usual for their category: more than double the median of
     * the previous 3 months' expenses in that category, and at least ₪100. Needs 3+ earlier samples.
     */
    fun unusual(month: YearMonth, txs: List<TransactionEntity>): List<Unusual> {
        val (from, to) = monthRange(month)
        val historyFrom = month.minusMonths(3).atDay(1).toEpochDay()
        val history = txs.filter { it.kind == TxKind.EXPENSE && it.date in historyFrom until from }.groupBy { it.category }
        return txs.filter { it.kind == TxKind.EXPENSE && it.date in from..to }.mapNotNull { t ->
            val h = history[t.category]?.map { it.amount }?.sorted() ?: return@mapNotNull null
            if (h.size < 3) return@mapNotNull null
            val median = h[h.size / 2]
            if (t.amount >= 10_000 && t.amount > median * 2) Unusual(t, median) else null
        }.sortedByDescending { it.tx.amount }
    }

    /** Income and expenses per month for the last [count] months (oldest first). */
    fun trend(end: YearMonth, count: Int, txs: List<TransactionEntity>, area: Area? = null): List<Triple<YearMonth, Long, Long>> =
        (count - 1 downTo 0).map { end.minusMonths(it.toLong()) }.map { m ->
            val (from, to) = monthRange(m)
            val l = txs.filter { it.date in from..to && (area == null || it.area == area) }
            Triple(m, l.filter { it.kind == TxKind.INCOME }.sumOf { it.amount }, l.filter { it.kind == TxKind.EXPENSE }.sumOf { it.amount })
        }

    /** Percentage change, or null when there is nothing to compare with. */
    fun change(previous: Long, current: Long): Int? = if (previous == 0L) null else (((current - previous) * 100) / previous).toInt()

    /** Days left in the month including today, for "how much can I spend per day". */
    fun daysLeft(today: LocalDate): Int = YearMonth.from(today).lengthOfMonth() - today.dayOfMonth + 1
}
