package app.lifeos.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * All money is stored in agorot (1/100 ₪) as Long. All dates are epoch days (LocalDate.toEpochDay),
 * all moments are epoch milliseconds.
 */

enum class Priority { LOW, NORMAL, HIGH }

enum class Area { PERSONAL, BUSINESS }

@Entity(tableName = "events", indices = [Index("startMillis")])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean = false,
    val location: String = "",
    val notes: String = "",
    val priority: Priority = Priority.NORMAL,
    /** Minutes before start to remind; null = no reminder. */
    val reminderMinutes: Int? = null,
    val area: Area = Area.PERSONAL,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "tasks", indices = [Index("dueDate"), Index("done"), Index("goalId")])
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val dueDate: Long? = null,
    /** Minutes after midnight. */
    val dueMinutes: Int? = null,
    val priority: Priority = Priority.NORMAL,
    val area: Area = Area.PERSONAL,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val goalId: Long? = null,
    /** Remind at this moment; null = none. */
    val remindAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

enum class TxKind { INCOME, EXPENSE }

@Entity(tableName = "transactions", indices = [Index("date"), Index("category")])
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: TxKind,
    val amount: Long,
    val category: String,
    val date: Long,
    val note: String = "",
    val area: Area = Area.PERSONAL,
    /** Set when generated from a recurring charge. */
    val recurringId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "recurring")
data class RecurringEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val kind: TxKind,
    val amount: Long,
    val category: String,
    /** 1..28 */
    val dayOfMonth: Int,
    val area: Area = Area.PERSONAL,
    val active: Boolean = true,
    /** Remind the day before the charge. */
    val remind: Boolean = true,
    /** Last month (yyyymm) a transaction was generated for. */
    val lastGeneratedMonth: Int = 0,
)

@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey val category: String,
    val monthlyAmount: Long,
)

@Entity(tableName = "customers")
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val email: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

enum class OrderStatus { OPEN, IN_PROGRESS, SHIPPED, DELIVERED, CANCELLED }

@Entity(
    tableName = "orders",
    indices = [Index("customerId"), Index("status")],
    foreignKeys = [ForeignKey(CustomerEntity::class, ["id"], ["customerId"], onDelete = ForeignKey.SET_NULL)],
)
data class OrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long?,
    val title: String,
    val amount: Long,
    val status: OrderStatus = OrderStatus.OPEN,
    val paid: Boolean = false,
    val dueDate: Long? = null,
    val trackingNumber: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val closedAt: Long? = null,
)

@Entity(tableName = "suppliers")
data class SupplierEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val email: String = "",
    val notes: String = "",
)

@Entity(tableName = "inventory", indices = [Index("supplierId")])
data class InventoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sku: String = "",
    val quantity: Int,
    val minQuantity: Int = 0,
    val unitCost: Long = 0,
    val supplierId: Long? = null,
)

enum class Repeat { NONE, DAILY, WEEKLY, MONTHLY, YEARLY }

enum class ReminderKind { GENERAL, TASK, EVENT, PAYMENT, BUSINESS, DOCUMENT }

@Entity(tableName = "reminders", indices = [Index("atMillis")])
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val note: String = "",
    val atMillis: Long,
    val repeat: Repeat = Repeat.NONE,
    val kind: ReminderKind = ReminderKind.GENERAL,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

enum class GoalType { FINANCIAL, BUSINESS, PERSONAL }

@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val type: GoalType,
    val longTerm: Boolean = false,
    val target: Double,
    val current: Double = 0.0,
    val unit: String = "",
    val dueDate: Long? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

enum class ListKind { SHOPPING, ERRANDS }

@Entity(tableName = "lists")
data class ListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: ListKind,
)

@Entity(
    tableName = "list_items",
    indices = [Index("listId")],
    foreignKeys = [ForeignKey(ListEntity::class, ["id"], ["listId"], onDelete = ForeignKey.CASCADE)],
)
data class ListItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: Long,
    val title: String,
    val category: String = "",
    val quantity: String = "",
    val done: Boolean = false,
    val dueDate: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String,
    /** File name inside the app's private documents folder. */
    val fileName: String,
    val mime: String,
    val sizeBytes: Long,
    val expiryDate: Long? = null,
    val notes: String = "",
    val addedAt: Long = System.currentTimeMillis(),
)

enum class PersonalDateKind { BIRTHDAY, WEDDING, YAHRZEIT }

/** A date remembered by its Hebrew date: Hebrew birthday, wedding anniversary, yahrzeit. */
@Entity(tableName = "personal_dates")
data class PersonalDateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: PersonalDateKind,
    val name: String,
    /** Gregorian date of the original event. */
    val gregorianDate: Long,
    /** The event happened after sunset (so it belongs to the next Hebrew day). */
    val afterSunset: Boolean,
    val hebrewYear: Int,
    val hebrewMonth: Int,
    val hebrewDay: Int,
    /** Remind this many days before (0 = on the day / the evening it begins). */
    val remindDaysBefore: Int = 1,
    val notes: String = "",
)

enum class ChatRole { USER, ASSISTANT }

@Entity(tableName = "ai_messages")
data class AiMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: ChatRole,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** The three states the spec requires: suggestion only, prepared and waiting, executed. */
enum class ActionStatus { SUGGESTION, PENDING, EXECUTED, REJECTED }

@Entity(tableName = "ai_actions", indices = [Index("messageId")])
data class AiActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long,
    val type: String,
    /** Simple key=value lines describing the action. */
    val payload: String,
    val summary: String,
    val status: ActionStatus,
    val createdAt: Long = System.currentTimeMillis(),
    val resolvedAt: Long? = null,
)
