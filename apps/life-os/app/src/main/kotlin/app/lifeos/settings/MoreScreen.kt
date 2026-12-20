package app.lifeos.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.lifeos.Routes
import app.lifeos.ui.LifeCard
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle

private data class Entry(val route: String, val title: String, val subtitle: String, val icon: ImageVector)

private val groups = listOf(
    "ניהול" to listOf(
        Entry(Routes.ASSISTANT, "העוזר", "שאלות, תכנון ופעולות באישור", Icons.Default.AutoAwesome),
        Entry(Routes.BUSINESS, "העסק", "הזמנות, לקוחות, ספקים ומלאי", Icons.Default.Storefront),
        Entry(Routes.GOALS, "יעדים", "כספיים, עסקיים ואישיים", Icons.Default.Flag),
        Entry(Routes.LISTS, "קניות וסידורים", "רשימות שאפשר להפוך למשימות", Icons.Default.ShoppingCart),
        Entry(Routes.DOCUMENTS, "מסמכים", "קבלות, חשבוניות, אחריות ותוקף", Icons.Default.Description),
        Entry(Routes.REMINDERS, "תזכורות", "חד־פעמיות וחוזרות", Icons.Default.NotificationsActive),
        Entry(Routes.SUMMARY, "סיכומים", "יומי ושבועי, עם המלצות", Icons.Default.Insights),
    ),
    "יהדות ולוח שנה" to listOf(
        Entry(Routes.ZMANIM, "זמני היום", "הדלקת נרות, צאת שבת וזמני תפילה", Icons.Default.WbTwilight),
        Entry(Routes.JEWISH, "תאריכים עבריים", "ימי הולדת, נישואין ויארצייט", Icons.Default.Cake),
        Entry(Routes.SETTINGS_CALENDAR, "שפה ולוח שנה", "תצוגה, חגים ושיטות חישוב", Icons.Default.Language),
    ),
    "מערכת" to listOf(
        Entry(Routes.CONNECTIONS, "חיבורים", "יומן Google, אנשי קשר, וואטסאפ, בנק וגיבוי", Icons.Default.Link),
        Entry(Routes.SETTINGS, "הגדרות", "מראה, התראות, אבטחה ונתונים", Icons.Default.Settings),
    ),
)

@Composable
fun MoreScreen(open: (String) -> Unit) {
    ScreenScaffold("עוד") { pad ->
        ScrollColumn(pad) {
            groups.forEach { (title, entries) ->
                SectionTitle(title)
                LifeCard(padding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp, horizontal = 14.dp)) {
                    entries.forEach { e ->
                        Row(
                            Modifier.fillMaxWidth().clickableRow { open(e.route) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                Icon(e.icon, null, tint = MaterialTheme.colorScheme.secondary)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(e.title, style = MaterialTheme.typography.titleSmall)
                                Text(e.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)
