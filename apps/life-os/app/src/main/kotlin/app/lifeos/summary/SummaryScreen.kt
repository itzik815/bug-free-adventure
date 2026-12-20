package app.lifeos.summary

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.lifeos.data.SnapshotSource
import app.lifeos.domain.Money
import app.lifeos.domain.Snapshot
import app.lifeos.domain.Summaries
import app.lifeos.ui.Fmt
import app.lifeos.ui.LifeCard
import app.lifeos.ui.LocalExtra
import app.lifeos.ui.Progress
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Segmented
import app.lifeos.ui.Stat
import app.lifeos.ui.collect
import java.time.LocalDate

@Composable
fun SummaryScreen(back: () -> Unit) {
    val snap by collect(initial = null as Snapshot?) { SnapshotSource.flow(this) }
    var weekly by rememberSaveable { mutableStateOf(LocalDate.now().dayOfWeek == java.time.DayOfWeek.SATURDAY || LocalDate.now().dayOfWeek == java.time.DayOfWeek.SUNDAY) }
    ScreenScaffold("סיכומים", onBack = back) { pad ->
        ScrollColumn(pad) {
            Segmented(listOf(false, true), weekly, { if (it) "שבועי" else "יומי" }, { weekly = it })
            val s = snap ?: return@ScrollColumn
            if (weekly) Weekly(s) else Daily(s)
        }
    }
}

@Composable
private fun Daily(s: Snapshot) {
    val x = LocalExtra.current
    val d = remember(s) { Summaries.daily(s.today, s) }
    Text(Fmt.long(d.date), style = MaterialTheme.typography.titleMedium)
    LifeCard {
        Row {
            Stat("הושלמו", d.completed.size.toString(), Modifier.weight(1f), x.income)
            Stat("נשארו פתוחות", d.stillOpen.size.toString(), Modifier.weight(1f), if (d.stillOpen.isEmpty()) MaterialTheme.colorScheme.onSurface else x.gold)
            Stat("אירועים", d.eventsCount.toString(), Modifier.weight(1f))
        }
        Row {
            Stat("הוצאות היום", Money.format(d.spent), Modifier.weight(1f), x.expense)
            Stat("הכנסות היום", Money.format(d.earned), Modifier.weight(1f), x.income)
        }
    }
    if (d.completed.isNotEmpty()) {
        SectionTitle("מה הושלם")
        LifeCard { d.completed.forEach { Text("✓ ${it.title}", style = MaterialTheme.typography.bodyLarge) } }
    }
    if (d.stillOpen.isNotEmpty()) {
        SectionTitle("מה נשאר")
        LifeCard { d.stillOpen.forEach { Text("• ${it.title}", style = MaterialTheme.typography.bodyLarge) } }
    }
    SectionTitle("מחר")
    LifeCard {
        if (d.tomorrow.isEmpty()) Text("אין עדיין משימות או אירועים למחר.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        d.tomorrow.forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun Weekly(s: Snapshot) {
    val x = LocalExtra.current
    val w = remember(s) { Summaries.weekly(s.today, s) }
    Text("${Fmt.dayMonth(w.from)} – ${Fmt.dayMonth(w.to)}", style = MaterialTheme.typography.titleMedium)
    LifeCard {
        Row {
            Stat("משימות שהושלמו", w.completed.toString(), Modifier.weight(1f), x.income)
            Stat("נוספו", w.created.toString(), Modifier.weight(1f))
            Stat("לא הושלמו", w.missed.size.toString(), Modifier.weight(1f), if (w.missed.isEmpty()) MaterialTheme.colorScheme.onSurface else x.gold)
        }
    }
    LifeCard {
        Row {
            Stat("הכנסות", Money.format(w.income), Modifier.weight(1f), x.income)
            Stat("הוצאות", Money.format(w.expenses), Modifier.weight(1f), x.expense)
        }
        Row {
            Stat("הכנסות עסק", Money.format(w.businessIncome), Modifier.weight(1f))
            Stat("הזמנות שנסגרו", w.ordersClosed.toString(), Modifier.weight(1f))
            Stat("פתוחות", w.ordersOpen.toString(), Modifier.weight(1f))
        }
    }
    if (w.goalsProgress.isNotEmpty()) {
        SectionTitle("יעדים")
        LifeCard {
            w.goalsProgress.forEach { (t, p) ->
                Text("$t · $p%", style = MaterialTheme.typography.bodyMedium)
                Progress(p / 100f)
            }
        }
    }
    SectionTitle("המלצות לשבוע הבא")
    LifeCard {
        if (w.recommendations.isEmpty()) Text("שבוע מאוזן. להמשיך כך.", color = x.income)
        w.recommendations.forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
    }
}
