package app.lifeos.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.lifeos.integrations.BankNotifications
import app.lifeos.integrations.ContactBirthdays
import app.lifeos.integrations.DeviceCalendar
import app.lifeos.integrations.PhoneCalendarSync
import app.lifeos.security.Backup
import app.lifeos.ui.ConfirmDialog
import app.lifeos.ui.Field
import app.lifeos.ui.LifeCard
import app.lifeos.ui.ScreenScaffold
import app.lifeos.ui.ScrollColumn
import app.lifeos.ui.SectionTitle
import app.lifeos.ui.SwitchRow
import app.lifeos.ui.appSettings
import app.lifeos.ui.container
import app.lifeos.ui.write
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Everything LIFE OS connects to on the phone. All free, no sign-up, nothing goes through our servers. */
@Composable
fun ConnectionsScreen(back: () -> Unit) {
    val s = appSettings() ?: return
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Re-read system state when returning from a system settings screen.
    var resumed by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumed++ }
        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
    }

    // ---- Phone calendar ----
    val readCal = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) c.write { settings.update { it.copy(deviceCalendar = true) } } }
    var calendars by remember { mutableStateOf<List<PhoneCalendarSync.WritableCalendar>?>(null) }
    var syncOn by remember { mutableStateOf(PhoneCalendarSync.enabled(context)) }
    var syncNote by remember { mutableStateOf<String?>(null) }
    fun loadCalendars() = scope.launch {
        val list = PhoneCalendarSync.writableCalendars(context)
        if (list.isEmpty()) syncNote = "לא נמצא יומן שאפשר לכתוב אליו. צריך חשבון Google מחובר בטלפון." else calendars = list
    }
    val writeCal = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.all { it }) loadCalendars() }

    // ---- Contacts ----
    var contactsNote by remember { mutableStateOf<String?>(null) }
    fun importBirthdays() = scope.launch {
        val r = ContactBirthdays.import(context, c.db)
        c.changed()
        contactsNote = buildList {
            add(if (r.added == 0) "לא נוספו ימי הולדת חדשים." else "נוספו ${r.added} ימי הולדת, עם התאריך העברי.")
            if (r.existing > 0) add("${r.existing} כבר היו ברשימה.")
            if (r.noYear > 0) add("${r.noYear} בלי שנת לידה, ולכן אי אפשר לחשב להם תאריך עברי. אפשר להוסיף ידנית בתאריכים עבריים.")
        }.joinToString(" ")
    }
    val readContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) importBirthdays() else contactsNote = "בלי הרשאה לאנשי הקשר אי אפשר לייבא." }

    // ---- Backup ----
    var password by remember { mutableStateOf("") }
    var backupNote by remember { mutableStateOf<String?>(null) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            backupNote = runCatching { Backup.export(context, uri, password.toCharArray()) }
                .fold({ "הגיבוי נשמר (${it / 1024} KB). שמרו את הסיסמה: בלעדיה אי אפשר לשחזר." }, { "הגיבוי נכשל: ${it.message ?: "שגיאה"}" })
            busy = false
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restoreUri = uri }

    ScreenScaffold("חיבורים", onBack = back) { pad ->
        ScrollColumn(pad) {
            Hint("הכול חינם, בלי הרשמה ובלי שרת: החיבורים עובדים דרך האפליקציות שכבר יש לך בטלפון.")

            SectionTitle("וואטסאפ ושיתוף")
            LifeCard {
                Text("שליחת הודעה לעוזר מכל אפליקציה", style = MaterialTheme.typography.titleMedium)
                Hint("בוואטסאפ, SMS או מייל: לחיצה ארוכה על הודעה ← שיתוף ← \"LIFE OS – לעוזר\". העוזר יציע להפוך אותה למשימה, פגישה, תזכורת או הוצאה.")
                Text("הודעות ללקוחות", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp))
                Hint("בעסק ← לקוחות והזמנות יש כפתור וואטסאפ: נפתחת שיחה עם הלקוח עם הודעה מוכנה על מצב ההזמנה. את ההודעה שולחים בעצמכם.")
            }

            SectionTitle("יומן Google")
            LifeCard {
                SwitchRow("הצגת אירועים מיומן הטלפון", s.deviceCalendar, { v ->
                    if (v && !DeviceCalendar.hasPermission(context)) readCal.launch(Manifest.permission.READ_CALENDAR)
                    else c.write { settings.update { it.copy(deviceCalendar = v) } }
                }, "אירועים מ־Google Calendar ומיומנים אחרים שבטלפון מופיעים בלוח של LIFE OS")
                SwitchRow("העתקת האירועים שלי ליומן Google", syncOn, { v ->
                    if (!v) { PhoneCalendarSync.disable(context); syncOn = false; syncNote = null }
                    else if (PhoneCalendarSync.hasPermission(context)) loadCalendars()
                    else writeCal.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                }, if (syncOn) "מעתיק אל: ${PhoneCalendarSync.calendarName(context)}" else "אירועים שנוצרים כאן יופיעו גם ב־Google Calendar, בכל מכשיר")
                syncNote?.let { Hint(it) }
            }

            SectionTitle("אנשי קשר")
            LifeCard {
                Text("ימי הולדת מאנשי הקשר", style = MaterialTheme.typography.titleMedium)
                Hint("מייבא ימי הולדת ששמורים באנשי הקשר (כולל Google Contacts) לתאריכים העבריים, ומחשב תאריך עברי ותזכורת.")
                OutlinedButton(onClick = {
                    if (ContactBirthdays.hasPermission(context)) importBirthdays() else readContacts.launch(Manifest.permission.READ_CONTACTS)
                }, modifier = Modifier.padding(top = 8.dp)) { Text("ייבוא ימי הולדת") }
                contactsNote?.let { Hint(it) }
                Hint("בהוספת לקוח או ספק בעסק אפשר גם לבחור אותו ישירות מאנשי הקשר.")
            }

            if (BankNotifications.available(context)) {
                SectionTitle("הבנק וכרטיס האשראי")
                LifeCard {
                    val access = remember(resumed) { BankNotifications.hasAccess(context) }
                    var on by remember { mutableStateOf(BankNotifications.enabled(context)) }
                    var auto by remember { mutableStateOf(BankNotifications.auto(context)) }
                    Text("הוצאות מהתראות של הבנק", style = MaterialTheme.typography.titleMedium)
                    Hint(if (auto) "כשמגיעה התראה או SMS על חיוב בכרטיס, ההוצאה נרשמת בכספים מיד, עם סכום, בית עסק וקטגוריה. בהתראה של LIFE OS יש כפתור \"ביטול\" אם זה לא נכון."
                        else "כשמגיעה התראה או SMS על חיוב בכרטיס, העוזר מציע לרשום את ההוצאה, וזה נרשם רק אחרי אישור שלך.")
                    Hint("הודעות וואטסאפ, טלגרם ומייל לא נקראות. המידע לא יוצא מהטלפון.")
                    if (!access) {
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, modifier = Modifier.padding(top = 8.dp)) { Text("מתן גישה להתראות") }
                        Hint("ברשימה שתיפתח: LIFE OS ← הפעלה.")
                    } else {
                        SwitchRow("זיהוי חיובים פעיל", on, { v -> BankNotifications.setEnabled(context, v); on = v })
                        if (on) SwitchRow("רישום אוטומטי בלי אישור", auto, { v -> BankNotifications.setAuto(context, v); auto = v },
                            if (auto) "נרשם מיד, עם אפשרות לבטל מההתראה" else "כל חיוב מחכה לאישור שלך אצל העוזר")
                        Text("ביטול הגישה בהגדרות הטלפון", color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().clickable {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.padding(vertical = 8.dp))
                    }
                }

            }

            SectionTitle("גיבוי ל־Google Drive")
            LifeCard {
                Hint("גיבוי מוצפן של כל המידע: יומן, משימות, כספים, עסק, מסמכים והגדרות. בבחירת מיקום השמירה בוחרים Google Drive (או כל מקום אחר).")
                Field(password, { password = it }, "סיסמה לגיבוי", keyboard = KeyboardType.Password,
                    supporting = "לפחות ${Backup.MIN_PASSWORD} תווים. הסיסמה לא נשמרת בשום מקום: בלעדיה אי אפשר לשחזר.")
                val okPass = password.length >= Backup.MIN_PASSWORD
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { createFile.launch("lifeos-backup-${LocalDate.now()}.lifeos") }, enabled = okPass && !busy) { Text("גיבוי עכשיו") }
                    OutlinedButton(onClick = { openFile.launch(arrayOf("*/*")) }, enabled = okPass && !busy) { Text("שחזור מגיבוי") }
                }
                if (busy) Hint("רגע…")
                backupNote?.let { Hint(it) }
            }

            SectionTitle("ניווט")
            LifeCard {
                Hint("לאירוע עם מיקום יש כפתור ניווט בלוח השנה: נפתחת אפליקציית הניווט שבחרת (Waze, Google Maps ועוד).")
            }
        }
    }

    calendars?.let { list ->
        AlertDialog(
            onDismissRequest = { calendars = null },
            title = { Text("לאיזה יומן להעתיק?") },
            text = {
                Column {
                    list.forEach { cal ->
                        Text("${cal.name}\n${cal.account}", modifier = Modifier.fillMaxWidth().clickable {
                            calendars = null
                            PhoneCalendarSync.enable(context, cal); syncOn = true
                            scope.launch {
                                val n = runCatching { PhoneCalendarSync.sync(context, c.db) }.getOrDefault(0)
                                syncNote = if (n == 0) "מוכן. אירועים חדשים יועתקו אוטומטית." else "הועתקו $n אירועים."
                            }
                        }.padding(vertical = 10.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { calendars = null }) { Text("ביטול") } },
        )
    }

    restoreUri?.let { uri ->
        ConfirmDialog("לשחזר מהגיבוי?", "כל המידע שבטלפון עכשיו יוחלף במידע מהגיבוי, והאפליקציה תיפתח מחדש.", "שחזור",
            onConfirm = {
                restoreUri = null
                scope.launch {
                    busy = true
                    runCatching { Backup.restore(context, uri, password.toCharArray()) }
                        .onFailure { backupNote = it.message ?: "השחזור נכשל" }
                    busy = false
                }
            }, onDismiss = { restoreUri = null }, destructive = true)
    }
}
