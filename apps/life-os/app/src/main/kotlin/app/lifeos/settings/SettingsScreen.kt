package app.lifeos.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.lifeos.Routes
import app.lifeos.data.AppSettings
import app.lifeos.data.ThemeMode
import app.lifeos.integrations.DeviceCalendar
import app.lifeos.notifications.Notifier
import app.lifeos.security.Biometric
import app.lifeos.security.DataWipe
import app.lifeos.ui.ConfirmDialog
import app.lifeos.ui.Field
import app.lifeos.ui.LifeCard
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.Segmented
import app.lifeos.ui.SwitchRow
import app.lifeos.ui.appSettings
import app.lifeos.ui.container
import app.lifeos.ui.write
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(back: () -> Unit, open: (String) -> Unit) {
    val s = appSettings() ?: return
    val c = container()
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    fun set(f: (AppSettings) -> AppSettings) = c.write { settings.update(f) }
    var name by remember(s.userName) { mutableStateOf(s.userName) }
    var url by remember(s.aiServerUrl) { mutableStateOf(s.aiServerUrl) }
    var wipe by remember { mutableStateOf(false) }
    var canNotify by remember { mutableStateOf(Notifier.canNotify(context)) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canNotify = it }
    val calPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) set { it.copy(deviceCalendar = true) } }
    LaunchedEffect(Unit) { canNotify = Notifier.canNotify(context) }

    ScreenScaffold("הגדרות", onBack = back) { pad ->
        ScrollColumn(pad) {
            SectionTitle("כללי")
            LifeCard {
                Field(name, { name = it }, "איך לקרוא לך?", supporting = "מופיע בברכה במסך הבית")
                if (name != s.userName) OutlinedButton(onClick = { set { it.copy(userName = name.trim()) } }) { Text("שמירת השם") }
                Label("מראה")
                Segmented(ThemeMode.entries, s.theme, { it.label }, { t -> set { it.copy(theme = t) } })
            }
            LifeCard(onClick = { open(Routes.SETTINGS_CALENDAR) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("שפה ולוח שנה", style = MaterialTheme.typography.titleMedium)
                        Hint("תצוגת לוח, חגים, זמנים ותזכורות יהודיות")
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null)
                }
            }

            SectionTitle("התראות")
            LifeCard {
                if (!canNotify) {
                    Text("ההתראות כבויות, ולכן תזכורות לא יופיעו.", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = {
                        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }) { Text("הפעלת התראות") }
                } else Hint("ההתראות פעילות.")
                SwitchRow("שקט בשבת ובחג", s.shabbatQuiet, { v -> set { it.copy(shabbatQuiet = v) } },
                    "מהדלקת נרות ועד צאת השבת או החג לא יוצגו התראות. תזכורות שנופלות בזמן הזה יגיעו במוצאי שבת או חג.")
                SwitchRow("סיכום יומי ב־21:00", s.dailySummary, { v -> set { it.copy(dailySummary = v) } }, "מה היה היום ומה מחכה מחר")
            }

            SectionTitle("חיבורים")
            LifeCard {
                SwitchRow("הצגת אירועים מיומן הטלפון", s.deviceCalendar, { v ->
                    if (v && !DeviceCalendar.hasPermission(context)) calPermission.launch(Manifest.permission.READ_CALENDAR)
                    else set { it.copy(deviceCalendar = v) }
                }, "כולל Google Calendar שמסונכרן לטלפון. קריאה בלבד.")
                Field(url, { url = it }, "כתובת שרת עוזר AI (רשות)", keyboard = KeyboardType.Uri,
                    supporting = "ריק: העוזר עובד במכשיר בלבד. לחיבור שרת ראו docs/ARCHITECTURE.md")
                if (url != s.aiServerUrl) OutlinedButton(onClick = {
                    val v = url.trim()
                    if (v.isEmpty() || v.startsWith("https://")) set { it.copy(aiServerUrl = v) }
                }, enabled = url.isBlank() || url.trim().startsWith("https://")) { Text("שמירת הכתובת") }
                if (url.isNotBlank() && !url.trim().startsWith("https://")) Text("הכתובת חייבת להתחיל ב־https://", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            SectionTitle("אבטחה ופרטיות")
            LifeCard {
                val bio = activity != null && Biometric.available(activity)
                SwitchRow("נעילה בטביעת אצבע או בקוד הטלפון", s.biometricLock && bio, { v ->
                    if (v && activity != null) Biometric.prompt(activity) { set { it.copy(biometricLock = true) } } else set { it.copy(biometricLock = false) }
                }, if (bio) "נדרש בכל פתיחה של האפליקציה" else "צריך להגדיר נעילת מסך בטלפון כדי להפעיל")
                Hint("כל המידע נשמר רק בטלפון הזה ולא מגובה לענן. האפליקציה לא שולחת מידע לשום מקום, חוץ משרת AI אם הגדרת אחד.")
                OutlinedButton(onClick = { wipe = true }, modifier = Modifier.padding(top = 8.dp)) { Text("מחיקת כל הנתונים", color = MaterialTheme.colorScheme.error) }
            }

            SectionTitle("אודות")
            LifeCard {
                val info = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
                Text("LIFE OS ${info.versionName}", style = MaterialTheme.typography.titleMedium)
                Hint("חישובי לוח עברי וזמנים: KosherJava Zmanim (LGPL 2.1). גופנים: Heebo ו־Rubik (OFL).")
                Text("הגדרות האפליקציה בטלפון", color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().clickable {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }.padding(vertical = 8.dp))
            }
        }
    }
    if (wipe) ConfirmDialog("למחוק את כל הנתונים?", "כל המשימות, האירועים, הכספים, המסמכים וההגדרות יימחקו מהטלפון. אי אפשר לבטל את זה.",
        "מחיקה", onConfirm = { wipe = false; scope.launch { DataWipe.wipe(context) } }, onDismiss = { wipe = false }, destructive = true)
}
