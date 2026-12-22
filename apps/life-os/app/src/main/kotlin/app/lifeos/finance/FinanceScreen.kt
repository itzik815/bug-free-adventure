package app.lifeos.finance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.lifeos.data.Area
import app.lifeos.data.BudgetEntity
import app.lifeos.data.RecurringEntity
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
import app.lifeos.ui.Progress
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
import java.time.LocalDate
import java.time.YearMonth

private enum class Tab(val label: String) { OVERVIEW("סקירה"), TX("תנועות"), BUDGET("תקציב"), RECURRING("קבועים") }

val EXPENSE_CATEGORIES = listOf("מזון", "דיור", "חשבונות", "תחבורה", "בריאות", "ביגוד", "חינוך", "ילדים", "בילוי", "מתנות", "תרומות", "עסק", "אחר")
val INCOME_CATEGORIES = listOf("משכורת", "עסק", "החזרים", "מתנות", "אחר")

@Composable
fun FinanceScreen(open: (String) -> Unit = {}) {
    val c = container()
    var tab by rememberSaveable { mutableStateOf(Tab.OVERVIEW) }
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthKey)
    var area by rememberSaveable { mutableStateOf<Area?>(null) }
    // Six months back is enough for trend and unusual-expense detection.
    val txs by collect(monthKey, initial = emptyList<TransactionEntity>()) {
        db.finance().between(month.minusMonths(5).atDay(1).toEpochDay(), month.atEndOfMonth().toEpochDay())
    }
    val budgets by collect(initial = emptyList<BudgetEntity>()) { db.finance().budgets() }
    val recurring by collect(initial = emptyList<RecurringEntity>()) { db.finance().recurring() }
    var editTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var editBudget by remember { mutableStateOf<BudgetEntity?>(null) }
    var editRec by remember { mutableStateOf<RecurringEntity?>(null) }

    ScreenScaffold("כספים", actions = {
        androidx.compose.material3.TextButton(onClick = { open(app.lifeos.Routes.STATEMENT) }) { Text("ייבוא דף חשבון") }
    }, fab = {
        ExtendedFloatingActionButton(onClick = {
            when (tab) {
                Tab.BUDGET -> editBudget = BudgetEntity("", 0)
                Tab.RECURRING -> editRec = RecurringEntity(title = "", kind = TxKind.EXPENSE, amount = 0, category = "חשבונות", dayOfMonth = 1)
                else -> editTx = TransactionEntity(kind = TxKind.EXPENSE, amount = 0, category = "", date = defaultDate(month))
            }
        }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(when (tab) { Tab.BUDGET -> "תקציב"; Tab.RECURRING -> "קבוע"; else -> "תנועה" }) })
    }) { pad ->
        ScrollColumn(pad) {
            Segmented(Tab.entries, tab, { it.label }, { tab = it })
            if (tab == Tab.OVERVIEW || tab == Tab.TX) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { monthKey = month.minusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "חודש קודם") }
                    Text(Fmt.month(month), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = { monthKey = month.plusMonths(1).toString() }, enabled = month < YearMonth.now().plusMonths(1)) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "חודש הבא") }
                }
                ChipChoice(listOf<Area?>(null, Area.PERSONAL, Area.BUSINESS), area, { it?.label ?: "הכול" }, { area = it })
            }
            when (tab) {
                Tab.OVERVIEW -> Overview(month, txs, budgets, area) { editTx = it }
                Tab.TX -> TxList(month, txs, area) { editTx = it }
                Tab.BUDGET -> BudgetTab(budgets, txs) { editBudget = it }
                Tab.RECURRING -> RecurringTab(recurring) { editRec = it }
            }
        }
    }
    editTx?.let { t ->
        TxEditor(t, onDismiss = { editTx = null },
            onSave = { e -> c.write { if (e.id == 0L) db.finance().insert(e) else db.finance().update(e) }; editTx = null },
            onDelete = if (t.id != 0L) ({ c.write { db.finance().delete(t) }; editTx = null }) else null)
    }
    editBudget?.let { b ->
        BudgetEditor(b, budgets, onDismiss = { editBudget = null },
            onSave = { e -> c.write { if (b.category.isNotEmpty() && b.category != e.category) db.finance().deleteBudget(b); db.finance().upsertBudget(e) }; editBudget = null },
            onDelete = if (b.category.isNotEmpty()) ({ c.write { db.finance().deleteBudget(b) }; editBudget = null }) else null)
    }
    editRec?.let { r ->
        RecurringEditor(r, onDismiss = { editRec = null },
            onSave = { e -> c.write { if (e.id == 0L) db.finance().insertRecurring(e) else db.finance().updateRecurring(e); app.lifeos.notifications.FinanceMaintenance.generateRecurring(context) }; editRec = null },
            onDelete = if (r.id != 0L) ({ c.write { db.finance().deleteRecurring(r) }; editRec = null }) else null)
    }
}

private fun defaultDate(month: YearMonth): Long {
    val today = LocalDate.now()
    return (if (YearMonth.from(today) == month) today else month.atDay(1)).toEpochDay()
}

@Composable
private fun Overview(month: YearMonth, txs: List<TransactionEntity>, budgets: List<BudgetEntity>, area: Area?, onTx: (TransactionEntity) -> Unit) {
    val x = LocalExtra.current
    val sum = remember(month, txs, budgets, area) { FinanceStats.summary(month, txs, budgets, area) }
    val prev = remember(month, txs, area) { FinanceStats.summary(month.minusMonths(1), txs, budgets, area) }
    val trend = remember(month, txs, area) { FinanceStats.trend(month, 6, txs, area) }
    val unusual = remember(month, txs) { FinanceStats.unusual(month, txs).filter { area == null || it.tx.area == area } }
    val today = LocalDate.now()

    if (sum.income == 0L && sum.expenses == 0L) {
        EmptyState("אין תנועות בחודש הזה", "מוסיפים הכנסה או הוצאה בכפתור למטה. הוצאות קבועות נרשמות לבד בכל חודש.")
    }
    LifeCard {
        Row {
            Stat("הכנסות", Money.format(sum.income), Modifier.weight(1f), x.income)
            Stat("הוצאות", Money.format(sum.expenses), Modifier.weight(1f), x.expense)
            Stat("יתרה", Money.format(sum.balance), Modifier.weight(1f), if (sum.balance >= 0) x.income else x.expense)
        }
        FinanceStats.change(prev.expenses, sum.expenses)?.let { ch ->
            Text(
                if (ch > 0) "ההוצאות גבוהות ב־$ch% מ${Fmt.MONTHS[month.minusMonths(1).monthValue - 1]}" else if (ch < 0) "ההוצאות נמוכות ב־${-ch}% מ${Fmt.MONTHS[month.minusMonths(1).monthValue - 1]}" else "ההוצאות כמו בחודש שעבר",
                style = MaterialTheme.typography.bodyMedium, color = if (ch > 10) x.expense else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (YearMonth.from(today) == month && (sum.totalBudget > 0 || sum.income > 0)) {
            val days = FinanceStats.daysLeft(today)
            val perDay = if (sum.remaining > 0) sum.remaining / days else 0
            Text(
                (if (sum.totalBudget > 0) "נשאר בתקציב: " else "נשאר מההכנסות: ") + ltr(Money.format(sum.remaining)) +
                    if (sum.remaining > 0) " · כ־${ltr(Money.format(perDay))} ליום ב־$days הימים שנשארו" else "",
                style = MaterialTheme.typography.bodyMedium, color = if (sum.remaining < 0) x.expense else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
    if (trend.any { it.second > 0 || it.third > 0 }) {
        SectionTitle("חצי שנה אחרונה")
        LifeCard { TrendChart(trend) }
    }
    if (sum.byCategory.isNotEmpty()) {
        SectionTitle("לפי קטגוריה")
        LifeCard {
            sum.byCategory.forEach { ct ->
                Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(ct.category, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(ltr(Money.format(ct.total)) + (ct.budget?.let { " / " + ltr(Money.format(it)) } ?: ""), style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
                            color = if (ct.overBudget) x.expense else MaterialTheme.colorScheme.onSurface)
                    }
                    val share = if (ct.budget != null) ct.usage else ct.total.toFloat() / sum.expenses.coerceAtLeast(1)
                    Progress(share, color = if (ct.overBudget) x.expense else if (ct.usage > 0.85f) x.gold else MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    if (unusual.isNotEmpty()) {
        SectionTitle("הוצאות חריגות")
        LifeCard {
            unusual.forEach { u ->
                Row(Modifier.fillMaxWidth().clickable { onTx(u.tx) }.padding(vertical = 6.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${u.tx.category}${if (u.tx.note.isNotBlank()) " · " + u.tx.note else ""}", style = MaterialTheme.typography.bodyLarge)
                        Text("בדרך כלל כ־${ltr(Money.format(u.typical))} · ${Fmt.short(LocalDate.ofEpochDay(u.tx.date))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(ltr(Money.format(u.tx.amount)), color = x.expense, style = MaterialTheme.typography.titleSmall.merge(NumberStyle))
                }
            }
        }
    }
}

@Composable
private fun TrendChart(data: List<Triple<YearMonth, Long, Long>>) {
    val x = LocalExtra.current
    val max = data.maxOf { maxOf(it.second, it.third) }.coerceAtLeast(1)
    val income = x.income; val expense = x.expense
    // Oldest month on the right, matching the RTL label row below.
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val slot = size.width / data.size
        val bar = slot * 0.28f
        data.forEachIndexed { i, (_, inc, exp) ->
            val x0 = size.width - (i + 1) * slot + slot * 0.18f // RTL: oldest on the right
            val hi = size.height * inc / max
            val he = size.height * exp / max
            drawRoundRect(income, Offset(x0, size.height - hi), Size(bar, hi), CornerRadius(6f, 6f))
            drawRoundRect(expense, Offset(x0 + bar + slot * 0.08f, size.height - he), Size(bar, he), CornerRadius(6f, 6f))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        data.forEach { (m, _, _) -> Text(Fmt.MONTHS[m.monthValue - 1].take(3), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("● הכנסות", color = income, style = MaterialTheme.typography.labelMedium)
        Text("● הוצאות", color = expense, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun TxList(month: YearMonth, txs: List<TransactionEntity>, area: Area?, onTx: (TransactionEntity) -> Unit) {
    val x = LocalExtra.current
    val (from, to) = FinanceStats.monthRange(month)
    val list = txs.filter { it.date in from..to && (area == null || it.area == area) }
    if (list.isEmpty()) { EmptyState("אין תנועות", "מוסיפים הכנסה או הוצאה בכפתור למטה."); return }
    list.groupBy { it.date }.toSortedMap(compareByDescending { it }).forEach { (d, l) ->
        SectionTitle(Fmt.relative(LocalDate.ofEpochDay(d)))
        LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            l.forEach { t ->
                Row(Modifier.fillMaxWidth().clickable { onTx(t) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.category, style = MaterialTheme.typography.bodyLarge)
                        val meta = listOfNotNull(t.note.takeIf { it.isNotBlank() }, t.area.takeIf { it == Area.BUSINESS }?.label, if (t.recurringId != null) "קבוע" else null)
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(ltr((if (t.kind == TxKind.INCOME) "+" else "-") + Money.format(t.amount)),
                        color = if (t.kind == TxKind.INCOME) x.income else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall.merge(NumberStyle))
                }
            }
        }
    }
}

@Composable
private fun BudgetTab(budgets: List<BudgetEntity>, txs: List<TransactionEntity>, onEdit: (BudgetEntity) -> Unit) {
    val x = LocalExtra.current
    val sum = remember(budgets, txs) { FinanceStats.summary(YearMonth.now(), txs, budgets) }
    if (budgets.isEmpty()) { EmptyState("עוד אין תקציב", "קובעים סכום חודשי לכל קטגוריה, והאפליקציה תתריע כשמתקרבים לגבול.", "הוספת תקציב") { onEdit(BudgetEntity("", 0)) }; return }
    LifeCard {
        Stat("סך התקציב החודשי", Money.format(budgets.sumOf { it.monthlyAmount }))
        Text("הוצאת עד עכשיו ${ltr(Money.format(sum.byCategory.filter { it.budget != null }.sumOf { it.total }))} בקטגוריות שיש להן תקציב", style = MaterialTheme.typography.bodySmall)
    }
    LifeCard {
        budgets.forEach { b ->
            val spent = sum.byCategory.firstOrNull { it.category == b.category }?.total ?: 0
            val use = if (b.monthlyAmount > 0) spent.toFloat() / b.monthlyAmount else 0f
            Column(Modifier.fillMaxWidth().clickable { onEdit(b) }.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row {
                    Text(b.category, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(ltr(Money.format(spent)) + " / " + ltr(Money.format(b.monthlyAmount)), style = MaterialTheme.typography.bodyMedium.merge(NumberStyle))
                }
                Progress(use, color = if (use > 1f) x.expense else if (use > 0.85f) x.gold else MaterialTheme.colorScheme.primary)
                if (use > 1f) Text("חריגה של ${ltr(Money.format(spent - b.monthlyAmount))}", color = x.expense, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun RecurringTab(list: List<RecurringEntity>, onEdit: (RecurringEntity) -> Unit) {
    val x = LocalExtra.current
    if (list.isEmpty()) { EmptyState("אין הוצאות או הכנסות קבועות", "שכר דירה, ועד בית, מנויים, משכורת. הן נרשמות לבד בכל חודש ביום שנקבע, עם תזכורת יום לפני."); return }
    LifeCard {
        Text("סה״כ קבועות בחודש: הוצאות ${ltr(Money.format(list.filter { it.active && it.kind == TxKind.EXPENSE }.sumOf { it.amount }))} · הכנסות ${ltr(Money.format(list.filter { it.active && it.kind == TxKind.INCOME }.sumOf { it.amount }))}",
            style = MaterialTheme.typography.bodyMedium)
    }
    LifeCard {
        list.forEach { r ->
            Row(Modifier.fillMaxWidth().clickable { onEdit(r) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.title, style = MaterialTheme.typography.bodyLarge, color = if (r.active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("ב־${r.dayOfMonth} בכל חודש · ${r.category}" + if (!r.active) " · מושהה" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(ltr(Money.format(r.amount)), color = if (r.kind == TxKind.INCOME) x.income else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall.merge(NumberStyle))
            }
        }
    }
}

@Composable
private fun TxEditor(initial: TransactionEntity, onDismiss: () -> Unit, onSave: (TransactionEntity) -> Unit, onDelete: (() -> Unit)?) {
    var kind by remember { mutableStateOf(initial.kind) }
    var amount by remember { mutableStateOf(if (initial.amount > 0) Money.toInput(initial.amount) else "") }
    var category by remember { mutableStateOf(initial.category) }
    var date by remember { mutableStateOf(LocalDate.ofEpochDay(initial.date)) }
    var note by remember { mutableStateOf(initial.note) }
    var area by remember { mutableStateOf(initial.area) }
    val parsed = Money.parse(amount)
    FormSheet(if (initial.id == 0L) "תנועה חדשה" else "עריכת תנועה", onDismiss = onDismiss, onDelete = onDelete,
        saveEnabled = parsed != null && parsed > 0 && category.isNotBlank(),
        onSave = { onSave(initial.copy(kind = kind, amount = parsed!!, category = category.trim(), date = date.toEpochDay(), note = note.trim(), area = area)) }) {
        Segmented(TxKind.entries, kind, { it.label }, { kind = it })
        Field(amount, { amount = it }, "סכום ב־₪", keyboard = KeyboardType.Decimal, supporting = if (amount.isNotBlank() && parsed == null) "סכום לא תקין" else null)
        Text("קטגוריה", style = MaterialTheme.typography.labelLarge)
        val cats = if (kind == TxKind.EXPENSE) EXPENSE_CATEGORIES else INCOME_CATEGORIES
        ChipChoice(cats, category.takeIf { it in cats }, { it }, { category = it })
        Field(category, { category = it }, "או קטגוריה אחרת")
        DateField("תאריך", date, { d -> d?.let { date = it } }, clearable = false)
        Field(note, { note = it }, "פירוט (רשות)")
        Segmented(Area.entries, area, { it.label }, { area = it })
    }
}

@Composable
private fun BudgetEditor(initial: BudgetEntity, all: List<BudgetEntity>, onDismiss: () -> Unit, onSave: (BudgetEntity) -> Unit, onDelete: (() -> Unit)?) {
    var category by remember { mutableStateOf(initial.category) }
    var amount by remember { mutableStateOf(if (initial.monthlyAmount > 0) Money.toInput(initial.monthlyAmount) else "") }
    val parsed = Money.parse(amount)
    val duplicate = category.trim() != initial.category && all.any { it.category == category.trim() }
    FormSheet(if (initial.category.isEmpty()) "תקציב חדש" else "עריכת תקציב", onDismiss = onDismiss, onDelete = onDelete,
        saveEnabled = category.isNotBlank() && parsed != null && parsed > 0 && !duplicate,
        onSave = { onSave(BudgetEntity(category.trim(), parsed!!)) }) {
        ChipChoice(EXPENSE_CATEGORIES.filter { c -> all.none { it.category == c } || c == initial.category }, category.takeIf { it in EXPENSE_CATEGORIES }, { it }, { category = it })
        Field(category, { category = it }, "קטגוריה", supporting = if (duplicate) "כבר יש תקציב לקטגוריה הזו" else null)
        Field(amount, { amount = it }, "סכום לחודש ב־₪", keyboard = KeyboardType.Decimal)
    }
}

@Composable
private fun RecurringEditor(initial: RecurringEntity, onDismiss: () -> Unit, onSave: (RecurringEntity) -> Unit, onDelete: (() -> Unit)?) {
    var title by remember { mutableStateOf(initial.title) }
    var kind by remember { mutableStateOf(initial.kind) }
    var amount by remember { mutableStateOf(if (initial.amount > 0) Money.toInput(initial.amount) else "") }
    var category by remember { mutableStateOf(initial.category) }
    var day by remember { mutableStateOf(initial.dayOfMonth) }
    var area by remember { mutableStateOf(initial.area) }
    var active by remember { mutableStateOf(initial.active) }
    var remind by remember { mutableStateOf(initial.remind) }
    val parsed = Money.parse(amount)
    FormSheet(if (initial.id == 0L) "תשלום קבוע חדש" else "עריכת תשלום קבוע", onDismiss = onDismiss, onDelete = onDelete,
        saveEnabled = title.isNotBlank() && parsed != null && parsed > 0 && category.isNotBlank(),
        onSave = { onSave(initial.copy(title = title.trim(), kind = kind, amount = parsed!!, category = category.trim(), dayOfMonth = day, area = area, active = active, remind = remind)) }) {
        Segmented(TxKind.entries, kind, { it.label }, { kind = it })
        Field(title, { title = it }, "שם (למשל: שכר דירה)")
        Field(amount, { amount = it }, "סכום ב־₪", keyboard = KeyboardType.Decimal)
        val cats = if (kind == TxKind.EXPENSE) EXPENSE_CATEGORIES else INCOME_CATEGORIES
        ChipChoice(cats, category.takeIf { it in cats }, { it }, { category = it })
        Text("יום בחודש", style = MaterialTheme.typography.labelLarge)
        ChipChoice((1..28).toList(), day, { it.toString() }, { day = it })
        Segmented(Area.entries, area, { it.label }, { area = it })
        SwitchRow("תזכורת יום לפני", remind, { remind = it })
        SwitchRow("פעיל", active, { active = it }, "כשפעיל, התנועה נרשמת לבד בכל חודש")
    }
}
