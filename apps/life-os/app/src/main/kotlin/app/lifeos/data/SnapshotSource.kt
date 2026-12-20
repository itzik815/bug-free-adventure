package app.lifeos.data

import app.lifeos.AppContainer
import app.lifeos.domain.Snapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Everything the assistant, insights and summaries read, as one live value. */
object SnapshotSource {
    private fun window(zone: ZoneId): Pair<Long, Long> {
        val today = LocalDate.now(zone)
        return today.minusDays(60).atStartOfDay(zone).toInstant().toEpochMilli() to today.plusDays(60).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    fun flow(c: AppContainer): Flow<Snapshot> {
        val zone = ZoneId.systemDefault()
        val (from, to) = window(zone)
        val today = LocalDate.now(zone)
        val db = c.db
        val flows: List<Flow<List<Any>>> = listOf(
            db.events().inRange(from, to),
            db.tasks().all(),
            db.finance().between(today.minusMonths(6).withDayOfMonth(1).toEpochDay(), today.plusMonths(1).toEpochDay()),
            db.finance().budgets(),
            db.finance().recurring(),
            db.business().orders(),
            db.business().inventory(),
            db.goals().all(),
        )
        return combine(flows) { a ->
            @Suppress("UNCHECKED_CAST")
            Snapshot(
                now = Instant.now(), zone = zone,
                events = a[0] as List<EventEntity>, tasks = a[1] as List<TaskEntity>, transactions = a[2] as List<TransactionEntity>,
                budgets = a[3] as List<BudgetEntity>, recurring = a[4] as List<RecurringEntity>, orders = a[5] as List<OrderEntity>,
                inventory = a[6] as List<InventoryEntity>, goals = a[7] as List<GoalEntity>,
            )
        }
    }

    suspend fun now(c: AppContainer): Snapshot = flow(c).first()
}
