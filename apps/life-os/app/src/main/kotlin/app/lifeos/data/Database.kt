package app.lifeos.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE endMillis >= :from AND startMillis < :to ORDER BY startMillis")
    fun inRange(from: Long, to: Long): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE endMillis >= :from AND startMillis < :to ORDER BY startMillis")
    suspend fun inRangeNow(from: Long, to: Long): List<EventEntity>

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun get(id: Long): EventEntity?

    @Query("SELECT * FROM events WHERE reminderMinutes IS NOT NULL AND startMillis >= :from")
    suspend fun withRemindersFrom(from: Long): List<EventEntity>

    @Insert suspend fun insert(e: EventEntity): Long
    @Update suspend fun update(e: EventEntity)
    @Delete suspend fun delete(e: EventEntity)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY done, CASE WHEN dueDate IS NULL THEN 1 ELSE 0 END, dueDate, dueMinutes, priority DESC, id DESC")
    fun all(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks")
    suspend fun allNow(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE dueDate BETWEEN :from AND :to ORDER BY dueMinutes")
    fun dueBetween(from: Long, to: Long): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): TaskEntity?

    @Query("SELECT * FROM tasks WHERE remindAt IS NOT NULL AND remindAt >= :from AND done = 0")
    suspend fun withRemindersFrom(from: Long): List<TaskEntity>

    @Insert suspend fun insert(t: TaskEntity): Long
    @Update suspend fun update(t: TaskEntity)
    @Delete suspend fun delete(t: TaskEntity)
}

@Dao
interface FinanceDao {
    @Query("SELECT * FROM transactions WHERE date BETWEEN :from AND :to ORDER BY date DESC, id DESC")
    fun between(from: Long, to: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE date BETWEEN :from AND :to")
    suspend fun betweenNow(from: Long, to: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TransactionEntity?

    @Insert suspend fun insert(t: TransactionEntity): Long
    @Update suspend fun update(t: TransactionEntity)
    @Delete suspend fun delete(t: TransactionEntity)

    @Query("SELECT * FROM recurring ORDER BY dayOfMonth")
    fun recurring(): Flow<List<RecurringEntity>>

    @Query("SELECT * FROM recurring WHERE active = 1")
    suspend fun activeRecurring(): List<RecurringEntity>

    @Insert suspend fun insertRecurring(r: RecurringEntity): Long
    @Update suspend fun updateRecurring(r: RecurringEntity)
    @Delete suspend fun deleteRecurring(r: RecurringEntity)

    @Query("SELECT * FROM budgets ORDER BY category")
    fun budgets(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets")
    suspend fun budgetsNow(): List<BudgetEntity>

    @Upsert suspend fun upsertBudget(b: BudgetEntity)
    @Delete suspend fun deleteBudget(b: BudgetEntity)
}

@Dao
interface BusinessDao {
    @Query("SELECT * FROM customers ORDER BY name")
    fun customers(): Flow<List<CustomerEntity>>
    @Insert suspend fun insertCustomer(c: CustomerEntity): Long
    @Update suspend fun updateCustomer(c: CustomerEntity)
    @Delete suspend fun deleteCustomer(c: CustomerEntity)

    @Query("SELECT * FROM orders ORDER BY CASE status WHEN 'OPEN' THEN 0 WHEN 'IN_PROGRESS' THEN 1 WHEN 'SHIPPED' THEN 2 ELSE 3 END, dueDate, id DESC")
    fun orders(): Flow<List<OrderEntity>>
    @Query("SELECT * FROM orders")
    suspend fun ordersNow(): List<OrderEntity>
    @Insert suspend fun insertOrder(o: OrderEntity): Long
    @Update suspend fun updateOrder(o: OrderEntity)
    @Delete suspend fun deleteOrder(o: OrderEntity)

    @Query("SELECT * FROM suppliers ORDER BY name")
    fun suppliers(): Flow<List<SupplierEntity>>
    @Insert suspend fun insertSupplier(s: SupplierEntity): Long
    @Update suspend fun updateSupplier(s: SupplierEntity)
    @Delete suspend fun deleteSupplier(s: SupplierEntity)

    @Query("SELECT * FROM inventory ORDER BY name")
    fun inventory(): Flow<List<InventoryEntity>>
    @Query("SELECT * FROM inventory")
    suspend fun inventoryNow(): List<InventoryEntity>
    @Insert suspend fun insertItem(i: InventoryEntity): Long
    @Update suspend fun updateItem(i: InventoryEntity)
    @Delete suspend fun deleteItem(i: InventoryEntity)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY active DESC, atMillis")
    fun all(): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminders WHERE active = 1")
    suspend fun activeNow(): List<ReminderEntity>
    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun get(id: Long): ReminderEntity?
    @Insert suspend fun insert(r: ReminderEntity): Long
    @Update suspend fun update(r: ReminderEntity)
    @Delete suspend fun delete(r: ReminderEntity)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM goals ORDER BY longTerm, dueDate")
    fun all(): Flow<List<GoalEntity>>
    @Query("SELECT * FROM goals")
    suspend fun allNow(): List<GoalEntity>
    @Insert suspend fun insert(g: GoalEntity): Long
    @Update suspend fun update(g: GoalEntity)
    @Delete suspend fun delete(g: GoalEntity)
}

@Dao
interface ListDao {
    @Query("SELECT * FROM lists ORDER BY kind, name")
    fun lists(): Flow<List<ListEntity>>
    @Insert suspend fun insertList(l: ListEntity): Long
    @Update suspend fun updateList(l: ListEntity)
    @Delete suspend fun deleteList(l: ListEntity)

    @Query("SELECT * FROM list_items WHERE listId = :listId ORDER BY done, category, id")
    fun items(listId: Long): Flow<List<ListItemEntity>>
    @Query("SELECT * FROM list_items WHERE done = 0")
    fun openItems(): Flow<List<ListItemEntity>>
    @Insert suspend fun insertItem(i: ListItemEntity): Long
    @Update suspend fun updateItem(i: ListItemEntity)
    @Delete suspend fun deleteItem(i: ListItemEntity)
    @Query("DELETE FROM list_items WHERE listId = :listId AND done = 1")
    suspend fun clearDone(listId: Long)
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY addedAt DESC")
    fun all(): Flow<List<DocumentEntity>>
    @Query("SELECT * FROM documents")
    suspend fun allNow(): List<DocumentEntity>
    @Insert suspend fun insert(d: DocumentEntity): Long
    @Update suspend fun update(d: DocumentEntity)
    @Delete suspend fun delete(d: DocumentEntity)
}

@Dao
interface PersonalDateDao {
    @Query("SELECT * FROM personal_dates ORDER BY name")
    fun all(): Flow<List<PersonalDateEntity>>
    @Query("SELECT * FROM personal_dates")
    suspend fun allNow(): List<PersonalDateEntity>
    @Insert suspend fun insert(p: PersonalDateEntity): Long
    @Update suspend fun update(p: PersonalDateEntity)
    @Delete suspend fun delete(p: PersonalDateEntity)
}

@Dao
interface AiDao {
    @Query("SELECT * FROM ai_messages ORDER BY createdAt, id")
    fun messages(): Flow<List<AiMessageEntity>>
    @Query("SELECT * FROM ai_actions ORDER BY createdAt, id")
    fun actions(): Flow<List<AiActionEntity>>
    @Query("SELECT * FROM ai_actions WHERE id = :id")
    suspend fun action(id: Long): AiActionEntity?
    @Insert suspend fun insertMessage(m: AiMessageEntity): Long
    @Insert suspend fun insertAction(a: AiActionEntity): Long
    @Update suspend fun updateAction(a: AiActionEntity)
    @Query("DELETE FROM ai_messages") suspend fun clearMessages()
    @Query("DELETE FROM ai_actions") suspend fun clearActions()
}

@Database(
    entities = [
        EventEntity::class, TaskEntity::class, TransactionEntity::class, RecurringEntity::class, BudgetEntity::class,
        CustomerEntity::class, OrderEntity::class, SupplierEntity::class, InventoryEntity::class, ReminderEntity::class,
        GoalEntity::class, ListEntity::class, ListItemEntity::class, DocumentEntity::class, PersonalDateEntity::class,
        AiMessageEntity::class, AiActionEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class LifeDatabase : RoomDatabase() {
    abstract fun events(): EventDao
    abstract fun tasks(): TaskDao
    abstract fun finance(): FinanceDao
    abstract fun business(): BusinessDao
    abstract fun reminders(): ReminderDao
    abstract fun goals(): GoalDao
    abstract fun lists(): ListDao
    abstract fun documents(): DocumentDao
    abstract fun personalDates(): PersonalDateDao
    abstract fun ai(): AiDao

    companion object {
        const val NAME = "lifeos.db"
        fun build(context: Context): LifeDatabase =
            Room.databaseBuilder(context, LifeDatabase::class.java, NAME).build()
    }
}
