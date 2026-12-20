package app.lifeos.business

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lifeos.data.Area
import app.lifeos.data.CustomerEntity
import app.lifeos.data.InventoryEntity
import app.lifeos.data.OrderEntity
import app.lifeos.data.OrderStatus
import app.lifeos.data.SupplierEntity
import app.lifeos.data.TransactionEntity
import app.lifeos.data.TxKind
import app.lifeos.domain.FinanceStats
import app.lifeos.domain.Money
import app.lifeos.ui.ChipChoice
import app.lifeos.ui.DateField
import app.lifeos.ui.EmptyState
import app.lifeos.ui.Field
import app.lifeos.ui.Fmt
import app.lifeos.ui.FormSheet
import app.lifeos.ui.LifeCard
import app.lifeos.ui.LocalExtra
import app.lifeos.ui.NumberStyle
import app.lifeos.ui.Pill
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Segmented
import app.lifeos.ui.Stat
import app.lifeos.ui.SwitchRow
import app.lifeos.ui.collect
import app.lifeos.ui.container
import app.lifeos.ui.label
import app.lifeos.ui.ltr
import app.lifeos.ui.write
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

private enum class Tab(val label: String) { ORDERS("הזמנות"), CUSTOMERS("לקוחות"), SUPPLIERS("ספקים"), STOCK("מלאי"), REPORT("דוח") }

private val OrderStatus.open get() = this == OrderStatus.OPEN || this == OrderStatus.IN_PROGRESS || this == OrderStatus.SHIPPED

@Composable
fun BusinessScreen(back: () -> Unit) {
    val c = container()
    var tab by rememberSaveable { mutableStateOf(Tab.ORDERS) }
    val orders by collect(initial = emptyList<OrderEntity>()) { db.business().orders() }
    val customers by collect(initial = emptyList<CustomerEntity>()) { db.business().customers() }
    val suppliers by collect(initial = emptyList<SupplierEntity>()) { db.business().suppliers() }
    val stock by collect(initial = emptyList<InventoryEntity>()) { db.business().inventory() }
    val month = YearMonth.now()
    val (mFrom, mTo) = FinanceStats.monthRange(month)
    val monthTx by collect(initial = emptyList<TransactionEntity>()) { db.finance().between(mFrom, mTo) }
    var order by remember { mutableStateOf<OrderEntity?>(null) }
    var customer by remember { mutableStateOf<CustomerEntity?>(null) }
    var supplier by remember { mutableStateOf<SupplierEntity?>(null) }
    var item by remember { mutableStateOf<InventoryEntity?>(null) }
    val today = LocalDate.now().toEpochDay()

    ScreenScaffold("העסק", onBack = back, fab = {
        if (tab != Tab.REPORT) ExtendedFloatingActionButton(onClick = {
            when (tab) {
                Tab.ORDERS -> order = OrderEntity(customerId = null, title = "", amount = 0)
                Tab.CUSTOMERS -> customer = CustomerEntity(name = "")
                Tab.SUPPLIERS -> supplier = SupplierEntity(name = "")
                else -> item = InventoryEntity(name = "", quantity = 0)
            }
        }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("הוספה") })
    }) { pad ->
        ScrollColumn(pad) {
            Segmented(Tab.entries, tab, { it.label }, { tab = it })
            when (tab) {
                Tab.ORDERS -> {
                    if (orders.isEmpty()) EmptyState("אין הזמנות", "מוסיפים הזמנה עם לקוח, סכום ותאריך אספקה. הזמנות באיחור יופיעו בהתראות.")
                    val (open, closed) = orders.partition { it.status.open }
                    if (open.isNotEmpty()) SectionTitle("פתוחות (${open.size})")
                    open.forEach { o -> OrderRow(o, customers, today) { order = o } }
                    if (closed.isNotEmpty()) SectionTitle("סגורות")
                    closed.take(30).forEach { o -> OrderRow(o, customers, today) { order = o } }
                }
                Tab.CUSTOMERS -> {
                    if (customers.isEmpty()) EmptyState("אין לקוחות", "שומרים פרטי קשר ורואים את היסטוריית ההזמנות של כל לקוח.")
                    customers.forEach { cu ->
                        val mine = orders.filter { it.customerId == cu.id }
                        ContactRow(cu.name, cu.phone, "${mine.size} הזמנות · ${ltr(Money.format(mine.filter { it.status != OrderStatus.CANCELLED }.sumOf { it.amount }))}") { customer = cu }
                    }
                }
                Tab.SUPPLIERS -> {
                    if (suppliers.isEmpty()) EmptyState("אין ספקים", "שומרים ספקים ומקשרים אותם לפריטי מלאי.")
                    suppliers.forEach { su -> ContactRow(su.name, su.phone, "${stock.count { it.supplierId == su.id }} פריטים במלאי") { supplier = su } }
                }
                Tab.STOCK -> {
                    if (stock.isEmpty()) EmptyState("המלאי ריק", "מוסיפים פריט עם כמות וכמות מינימום. כשהמלאי יורד מתחת למינימום מקבלים התראה.")
                    val low = stock.filter { it.quantity <= it.minQuantity && it.minQuantity > 0 }
                    if (low.isNotEmpty()) Text("${low.size} פריטים במלאי נמוך", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
                    stock.forEach { s -> StockRow(s, suppliers, onClick = { item = s }, onDelta = { d -> c.write { db.business().updateItem(s.copy(quantity = (s.quantity + d).coerceAtLeast(0))) } }) }
                }
                Tab.REPORT -> Report(month, orders, stock, monthTx, today)
            }
        }
    }
    order?.let { o ->
        OrderEditor(o, customers, onDismiss = { order = null }, onDelete = if (o.id != 0L) ({ c.write { db.business().deleteOrder(o) }; order = null }) else null,
            onSave = { e, recordIncome ->
                c.write {
                    if (e.id == 0L) db.business().insertOrder(e) else db.business().updateOrder(e)
                    if (recordIncome) db.finance().insert(TransactionEntity(kind = TxKind.INCOME, amount = e.amount, category = "עסק", date = LocalDate.now().toEpochDay(),
                        note = e.title + (customers.firstOrNull { it.id == e.customerId }?.let { " · ${it.name}" } ?: ""), area = Area.BUSINESS))
                }
                order = null
            })
    }
    customer?.let { cu ->
        ContactEditor("לקוח", cu.name, cu.phone, cu.email, cu.notes, isNew = cu.id == 0L, onDismiss = { customer = null },
            onDelete = if (cu.id != 0L) ({ c.write { db.business().deleteCustomer(cu) }; customer = null }) else null) { n, p, e, notes ->
            val v = cu.copy(name = n, phone = p, email = e, notes = notes)
            c.write { if (v.id == 0L) db.business().insertCustomer(v) else db.business().updateCustomer(v) }; customer = null
        }
    }
    supplier?.let { su ->
        ContactEditor("ספק", su.name, su.phone, su.email, su.notes, isNew = su.id == 0L, onDismiss = { supplier = null },
            onDelete = if (su.id != 0L) ({ c.write { db.business().deleteSupplier(su) }; supplier = null }) else null) { n, p, e, notes ->
            val v = su.copy(name = n, phone = p, email = e, notes = notes)
            c.write { if (v.id == 0L) db.business().insertSupplier(v) else db.business().updateSupplier(v) }; supplier = null
        }
    }
    item?.let { it0 ->
        StockEditor(it0, suppliers, onDismiss = { item = null }, onDelete = if (it0.id != 0L) ({ c.write { db.business().deleteItem(it0) }; item = null }) else null) { v ->
            c.write { if (v.id == 0L) db.business().insertItem(v) else db.business().updateItem(v) }; item = null
        }
    }
}

@Composable
private fun OrderRow(o: OrderEntity, customers: List<CustomerEntity>, today: Long, onClick: () -> Unit) {
    val x = LocalExtra.current
    val context = LocalContext.current
    val cust = customers.firstOrNull { it.id == o.customerId }
    val late = o.status.open && o.dueDate != null && o.dueDate < today
    LifeCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(o.title, style = MaterialTheme.typography.titleSmall)
                val meta = listOfNotNull(
                    customers.firstOrNull { it.id == o.customerId }?.name,
                    o.dueDate?.let { "אספקה " + Fmt.relative(LocalDate.ofEpochDay(it)) },
                    o.trackingNumber.takeIf { it.isNotBlank() }?.let { "מעקב " + ltr(it) },
                )
                if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(ltr(Money.format(o.amount)), style = MaterialTheme.typography.titleSmall.merge(NumberStyle))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (late) Pill("באיחור", MaterialTheme.colorScheme.error)
                    Pill(o.status.label, if (o.status.open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    if (!o.paid && o.status != OrderStatus.CANCELLED) Pill("לא שולם", x.gold)
                }
            }
            if (cust != null && cust.phone.isNotBlank()) IconButton(onClick = {
                app.lifeos.integrations.Apps.whatsapp(context, cust.phone, app.lifeos.integrations.Apps.orderMessage(cust.name, o))
            }) { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "עדכון ללקוח בוואטסאפ", tint = androidx.compose.ui.graphics.Color(0xFF25A244)) }
        }
    }
}

@Composable
private fun ContactRow(name: String, phone: String, meta: String, onClick: () -> Unit) {
    val context = LocalContext.current
    LifeCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(listOf(ltr(phone).takeIf { phone.isNotBlank() }, meta).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (phone.isNotBlank()) {
                IconButton(onClick = { app.lifeos.integrations.Apps.whatsapp(context, phone) }) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "וואטסאפ", tint = androidx.compose.ui.graphics.Color(0xFF25A244))
                }
                IconButton(onClick = { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }) {
                    Icon(Icons.Default.Call, contentDescription = "חיוג", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun StockRow(s: InventoryEntity, suppliers: List<SupplierEntity>, onClick: () -> Unit, onDelta: (Int) -> Unit) {
    val low = s.minQuantity > 0 && s.quantity <= s.minQuantity
    LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onClick)) {
                Text(s.name, style = MaterialTheme.typography.titleSmall)
                val meta = listOfNotNull(s.sku.takeIf { it.isNotBlank() }?.let { ltr(it) }, "מינימום ${s.minQuantity}".takeIf { s.minQuantity > 0 },
                    suppliers.firstOrNull { it.id == s.supplierId }?.name)
                if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { onDelta(-1) }, enabled = s.quantity > 0) { Icon(Icons.Default.Remove, "פחות") }
            Text(s.quantity.toString(), style = MaterialTheme.typography.titleMedium.merge(NumberStyle), color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = { onDelta(1) }) { Icon(Icons.Default.Add, "עוד") }
        }
    }
}

@Composable
private fun Report(month: YearMonth, orders: List<OrderEntity>, stock: List<InventoryEntity>, tx: List<TransactionEntity>, today: Long) {
    val x = LocalExtra.current
    val zone = ZoneId.systemDefault()
    val inMonth = orders.filter { YearMonth.from(Instant.ofEpochMilli(it.createdAt).atZone(zone)) == month && it.status != OrderStatus.CANCELLED }
    val open = orders.filter { it.status.open }
    val unpaid = orders.filter { !it.paid && it.status != OrderStatus.CANCELLED }
    val late = open.filter { it.dueDate != null && it.dueDate < today }
    val biz = tx.filter { it.area == Area.BUSINESS }
    val income = biz.filter { it.kind == TxKind.INCOME }.sumOf { it.amount }
    val expenses = biz.filter { it.kind == TxKind.EXPENSE }.sumOf { it.amount }
    SectionTitle("${Fmt.month(month)}")
    LifeCard {
        Row {
            Stat("הכנסות עסק", Money.format(income), Modifier.weight(1f), x.income)
            Stat("הוצאות עסק", Money.format(expenses), Modifier.weight(1f), x.expense)
        }
        Stat("רווח", Money.format(income - expenses), color = if (income >= expenses) x.income else x.expense)
        Text("לפי תנועות בכספים שסומנו ״עסקי״", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LifeCard {
        Row {
            Stat("הזמנות החודש", inMonth.size.toString(), Modifier.weight(1f))
            Stat("שווי", Money.format(inMonth.sumOf { it.amount }), Modifier.weight(1f))
        }
        Row {
            Stat("פתוחות", open.size.toString(), Modifier.weight(1f))
            Stat("באיחור", late.size.toString(), Modifier.weight(1f), if (late.isEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        }
        Stat("ממתין לתשלום", Money.format(unpaid.sumOf { it.amount }), color = if (unpaid.isEmpty()) MaterialTheme.colorScheme.onSurface else x.gold)
    }
    LifeCard {
        Row {
            Stat("פריטים במלאי", stock.sumOf { it.quantity }.toString(), Modifier.weight(1f))
            Stat("שווי מלאי", Money.format(stock.sumOf { it.unitCost * it.quantity }), Modifier.weight(1f))
        }
        val low = stock.filter { it.minQuantity > 0 && it.quantity <= it.minQuantity }
        if (low.isNotEmpty()) Text("להזמין: " + low.joinToString { "${it.name} (${it.quantity})" }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun OrderEditor(initial: OrderEntity, customers: List<CustomerEntity>, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (OrderEntity, Boolean) -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var customerId by remember { mutableStateOf(initial.customerId) }
    var amount by remember { mutableStateOf(if (initial.amount > 0) Money.toInput(initial.amount) else "") }
    var status by remember { mutableStateOf(initial.status) }
    var paid by remember { mutableStateOf(initial.paid) }
    var due by remember { mutableStateOf(initial.dueDate?.let(LocalDate::ofEpochDay)) }
    var tracking by remember { mutableStateOf(initial.trackingNumber) }
    var notes by remember { mutableStateOf(initial.notes) }
    var recordIncome by remember { mutableStateOf(true) }
    val parsed = Money.parse(amount)
    val newlyPaid = paid && !initial.paid
    FormSheet(if (initial.id == 0L) "הזמנה חדשה" else "עריכת הזמנה", onDismiss = onDismiss, onDelete = onDelete,
        saveEnabled = title.isNotBlank() && parsed != null,
        onSave = {
            val closed = !status.open
            onSave(initial.copy(title = title.trim(), customerId = customerId, amount = parsed!!, status = status, paid = paid, dueDate = due?.toEpochDay(),
                trackingNumber = tracking.trim(), notes = notes.trim(),
                closedAt = if (closed) initial.closedAt ?: System.currentTimeMillis() else null), newlyPaid && recordIncome && parsed > 0)
        }) {
        Field(title, { title = it }, "מה הוזמן")
        if (customers.isNotEmpty()) {
            Text("לקוח", style = MaterialTheme.typography.labelLarge)
            ChipChoice(listOf<Long?>(null) + customers.map { it.id }, customerId, { id -> customers.firstOrNull { it.id == id }?.name ?: "בלי" }, { customerId = it })
        }
        Field(amount, { amount = it }, "סכום ב־₪", keyboard = KeyboardType.Decimal)
        Text("סטטוס", style = MaterialTheme.typography.labelLarge)
        ChipChoice(OrderStatus.entries, status, { it.label }, { status = it })
        SwitchRow("שולם", paid, { paid = it })
        if (newlyPaid) SwitchRow("לרשום כהכנסה בכספים", recordIncome, { recordIncome = it }, "הכנסה עסקית בסכום ההזמנה, בתאריך של היום")
        DateField("תאריך אספקה", due, { due = it })
        Field(tracking, { tracking = it }, "מספר מעקב משלוח")
        Field(notes, { notes = it }, "הערות", singleLine = false)
    }
}

@Composable
private fun ContactEditor(kind: String, name0: String, phone0: String, email0: String, notes0: String, isNew: Boolean, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf(name0) }
    var phone by remember { mutableStateOf(phone0) }
    var email by remember { mutableStateOf(email0) }
    var notes by remember { mutableStateOf(notes0) }
    val ctx = LocalContext.current
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(app.lifeos.integrations.Apps.PickPhone()) { uri ->
        uri?.let { app.lifeos.integrations.Apps.readPicked(ctx, it) }?.let { (n, p) -> if (name.isBlank()) name = n; phone = p }
    }
    FormSheet(if (isNew) "$kind חדש" else "עריכת $kind", onDismiss = onDismiss, onDelete = onDelete, saveEnabled = name.isNotBlank(),
        onSave = { onSave(name.trim(), phone.trim(), email.trim(), notes.trim()) }) {
        androidx.compose.material3.OutlinedButton(onClick = { runCatching { pick.launch(Unit) } }) { Text("בחירה מאנשי הקשר") }
        Field(name, { name = it }, "שם")
        Field(phone, { phone = it }, "טלפון", keyboard = KeyboardType.Phone)
        Field(email, { email = it }, "אימייל", keyboard = KeyboardType.Email)
        Field(notes, { notes = it }, "הערות", singleLine = false)
    }
}

@Composable
private fun StockEditor(initial: InventoryEntity, suppliers: List<SupplierEntity>, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (InventoryEntity) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var sku by remember { mutableStateOf(initial.sku) }
    var qty by remember { mutableStateOf(initial.quantity.toString()) }
    var min by remember { mutableStateOf(initial.minQuantity.toString()) }
    var cost by remember { mutableStateOf(if (initial.unitCost > 0) Money.toInput(initial.unitCost) else "") }
    var supplierId by remember { mutableStateOf(initial.supplierId) }
    val q = qty.toIntOrNull(); val m = min.toIntOrNull(); val uc = if (cost.isBlank()) 0L else Money.parse(cost)
    FormSheet(if (initial.id == 0L) "פריט חדש" else "עריכת פריט", onDismiss = onDismiss, onDelete = onDelete,
        saveEnabled = name.isNotBlank() && q != null && q >= 0 && m != null && m >= 0 && uc != null,
        onSave = { onSave(initial.copy(name = name.trim(), sku = sku.trim(), quantity = q!!, minQuantity = m!!, unitCost = uc!!, supplierId = supplierId)) }) {
        Field(name, { name = it }, "שם הפריט")
        Field(sku, { sku = it }, "מק״ט (רשות)")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(qty, { qty = it.filter(Char::isDigit) }, "כמות", Modifier.weight(1f), keyboard = KeyboardType.Number)
            Field(min, { min = it.filter(Char::isDigit) }, "מינימום", Modifier.weight(1f), keyboard = KeyboardType.Number)
        }
        Field(cost, { cost = it }, "עלות ליחידה ב־₪", keyboard = KeyboardType.Decimal)
        if (suppliers.isNotEmpty()) {
            Text("ספק", style = MaterialTheme.typography.labelLarge)
            ChipChoice(listOf<Long?>(null) + suppliers.map { it.id }, supplierId, { id -> suppliers.firstOrNull { it.id == id }?.name ?: "בלי" }, { supplierId = it })
        }
    }
}
