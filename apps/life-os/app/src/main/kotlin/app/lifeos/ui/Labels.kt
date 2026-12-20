package app.lifeos.ui

import app.lifeos.data.ActionStatus
import app.lifeos.data.Area
import app.lifeos.data.GoalType
import app.lifeos.data.ListKind
import app.lifeos.data.OrderStatus
import app.lifeos.data.PersonalDateKind
import app.lifeos.data.Priority
import app.lifeos.data.ReminderKind
import app.lifeos.data.Repeat
import app.lifeos.data.TxKind

/** Hebrew labels for the data enums, kept in one place. */
val Priority.label get() = when (this) { Priority.LOW -> "נמוכה"; Priority.NORMAL -> "רגילה"; Priority.HIGH -> "גבוהה" }
val Area.label get() = when (this) { Area.PERSONAL -> "אישי"; Area.BUSINESS -> "עסקי" }
val TxKind.label get() = when (this) { TxKind.INCOME -> "הכנסה"; TxKind.EXPENSE -> "הוצאה" }
val OrderStatus.label get() = when (this) {
    OrderStatus.OPEN -> "חדשה"; OrderStatus.IN_PROGRESS -> "בטיפול"; OrderStatus.SHIPPED -> "נשלחה"
    OrderStatus.DELIVERED -> "נמסרה"; OrderStatus.CANCELLED -> "בוטלה"
}
val Repeat.label get() = when (this) {
    Repeat.NONE -> "חד־פעמי"; Repeat.DAILY -> "כל יום"; Repeat.WEEKLY -> "כל שבוע"; Repeat.MONTHLY -> "כל חודש"; Repeat.YEARLY -> "כל שנה"
}
val ReminderKind.label get() = when (this) {
    ReminderKind.GENERAL -> "כללית"; ReminderKind.TASK -> "משימה"; ReminderKind.EVENT -> "אירוע"
    ReminderKind.PAYMENT -> "תשלום"; ReminderKind.BUSINESS -> "עסק"; ReminderKind.DOCUMENT -> "מסמך"
}
val GoalType.label get() = when (this) { GoalType.FINANCIAL -> "כספי"; GoalType.BUSINESS -> "עסקי"; GoalType.PERSONAL -> "אישי" }
val ListKind.label get() = when (this) { ListKind.SHOPPING -> "קניות"; ListKind.ERRANDS -> "סידורים" }
val PersonalDateKind.label get() = when (this) {
    PersonalDateKind.BIRTHDAY -> "יום הולדת עברי"; PersonalDateKind.WEDDING -> "יום נישואין עברי"; PersonalDateKind.YAHRZEIT -> "יארצייט"
}
val ActionStatus.label get() = when (this) {
    ActionStatus.SUGGESTION -> "הצעה"; ActionStatus.PENDING -> "מחכה לאישור"; ActionStatus.EXECUTED -> "בוצע"; ActionStatus.REJECTED -> "נדחה"
}

fun reminderLabel(m: Int?): String = when (m) {
    null -> "בלי"; 0 -> "בזמן"; 60 -> "שעה לפני"; 1440 -> "יום לפני"; 120 -> "שעתיים לפני"
    else -> "$m דק׳ לפני"
}
