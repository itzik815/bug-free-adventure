package app.lifeos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.lifeos.ai.AssistantScreen
import app.lifeos.ai.FloatingAssistant
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.unit.dp
import app.lifeos.business.BusinessScreen
import app.lifeos.calendar.CalendarScreen
import app.lifeos.dashboard.DashboardScreen
import app.lifeos.documents.DocumentsScreen
import app.lifeos.finance.FinanceScreen
import app.lifeos.goals.GoalsScreen
import app.lifeos.jewish.PersonalDatesScreen
import app.lifeos.jewish.ZmanimScreen
import app.lifeos.reminders.RemindersScreen
import app.lifeos.settings.LanguageCalendarSettingsScreen
import app.lifeos.settings.MoreScreen
import app.lifeos.settings.SettingsScreen
import app.lifeos.shopping.ListsScreen
import app.lifeos.summary.SummaryScreen
import app.lifeos.tasks.TasksScreen

object Routes {
    const val HOME = "home"
    const val CALENDAR = "calendar"
    const val TASKS = "tasks"
    const val FINANCE = "finance"
    const val MORE = "more"
    const val BUSINESS = "business"
    const val GOALS = "goals"
    const val LISTS = "lists"
    const val DOCUMENTS = "documents"
    const val REMINDERS = "reminders"
    const val ASSISTANT = "assistant"
    const val ZMANIM = "zmanim"
    const val JEWISH = "jewish"
    const val SUMMARY = "summary"
    const val SETTINGS = "settings"
    const val SETTINGS_CALENDAR = "settings_calendar"
    const val CONNECTIONS = "connections"
    const val STATEMENT = "statement"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "בית", Icons.Default.Home),
    Tab(Routes.CALENDAR, "לוח שנה", Icons.Default.CalendarMonth),
    Tab(Routes.TASKS, "משימות", Icons.Default.CheckCircle),
    Tab(Routes.FINANCE, "כספים", Icons.Default.AccountBalanceWallet),
    Tab(Routes.MORE, "עוד", Icons.Default.GridView),
)

/** Notification routes → screens. */
private fun mapRoute(r: String) = when (r) {
    "jewish" -> Routes.ZMANIM
    "business" -> Routes.BUSINESS
    "documents" -> Routes.DOCUMENTS
    "reminders" -> Routes.REMINDERS
    "summary" -> Routes.SUMMARY
    "finance" -> Routes.FINANCE
    "calendar" -> Routes.CALENDAR
    "assistant" -> Routes.ASSISTANT
    "tasks" -> Routes.TASKS
    "statement" -> Routes.STATEMENT
    else -> Routes.HOME
}

@Composable
fun LifeNavigation(activity: MainActivity) {
    val nav = rememberNavController()
    val pending by activity.pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(pending) {
        pending?.let { nav.navigate(mapRoute(it)) { launchSingleTop = true }; activity.pendingRoute.value = null }
    }
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val showBar = tabs.any { it.route == current }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBar) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = current == t.route,
                        onClick = { nav.go(t.route) },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
            NavHost(nav, startDestination = Routes.HOME) {
                val open: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
                val back: () -> Unit = { nav.popBackStack() }
                composable(Routes.HOME) { DashboardScreen(open) }
                composable(Routes.CALENDAR) { CalendarScreen(open) }
                composable(Routes.TASKS) { TasksScreen() }
                composable(Routes.FINANCE) { FinanceScreen(open) }
                composable(Routes.MORE) { MoreScreen(open) }
                composable(Routes.BUSINESS) { BusinessScreen(back) }
                composable(Routes.GOALS) { GoalsScreen(back) }
                composable(Routes.LISTS) { ListsScreen(back) }
                composable(Routes.DOCUMENTS) { DocumentsScreen(back) }
                composable(Routes.REMINDERS) { RemindersScreen(back) }
                composable(Routes.ASSISTANT) { AssistantScreen(back, open) }
                composable(Routes.ZMANIM) { ZmanimScreen(back, open) }
                composable(Routes.JEWISH) { PersonalDatesScreen(back) }
                composable(Routes.SUMMARY) { SummaryScreen(back) }
                composable(Routes.SETTINGS) { SettingsScreen(back, open) }
                composable(Routes.SETTINGS_CALENDAR) { LanguageCalendarSettingsScreen(back) }
                composable(Routes.CONNECTIONS) { app.lifeos.settings.ConnectionsScreen(back) }
                composable(Routes.STATEMENT) { app.lifeos.finance.StatementScreen(back) }
            }
            if (current != null && current != Routes.ASSISTANT) {
                val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                FloatingAssistant(bottomInset = if (showBar) 0.dp else navBar) { nav.navigate(Routes.ASSISTANT) { launchSingleTop = true } }
            }
        }
    }
}

private fun NavHostController.go(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
