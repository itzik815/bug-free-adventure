package app.lifeos.jewish

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.lifeos.AppContainer
import app.lifeos.Routes
import app.lifeos.integrations.DeviceLocation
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
import app.lifeos.ui.appSettings
import app.lifeos.ui.container
import app.lifeos.ui.ltr
import app.lifeos.ui.write
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun ZmanimScreen(back: () -> Unit, open: (String) -> Unit) {
    val s = appSettings() ?: return
    val c = container()
    var day by rememberSaveable { mutableStateOf(LocalDate.now(s.place.zone).toEpochDay()) }
    val date = LocalDate.ofEpochDay(day)
    var picking by remember { mutableStateOf(false) }
    val engine = remember(s.inIsrael) { JewishUi.engine(s) }
    val jd = remember(date, s.inIsrael) { engine.day(date) }
    val zm = remember(date, s.place, s.zmanim) { ZmanimEngine(s.zmanim).day(s.place, date, jd) }
    val zone = s.place.zone
    val x = LocalExtra.current

    ScreenScaffold("זמני היום", onBack = back, actions = {
        IconButton(onClick = { open(Routes.SETTINGS_CALENDAR) }) { Icon(Icons.Default.Tune, contentDescription = "שיטת חישוב") }
    }) { pad ->
        ScrollColumn(pad) {
            LifeCard(onClick = { picking = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LocationOn, null, tint = MaterialTheme.colorScheme.secondary)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(s.place.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            (if (s.inIsrael) "לוח ארץ ישראל" else "לוח חוץ לארץ") + " · אזור זמן " + ltr(s.place.zoneId),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("החלפה", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { day-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "יום קודם") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Fmt.long(date), style = MaterialTheme.typography.titleMedium)
                    Text(HebrewFormat.full(jd.hebrew), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                }
                IconButton(onClick = { day++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "יום הבא") }
            }
            if (date != LocalDate.now(zone)) TextButton(onClick = { day = LocalDate.now(zone).toEpochDay() }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("חזרה להיום") }

            val labels = JewishUi.visible(jd, s)
            if (labels.isNotEmpty() || jd.parsha != null || jd.omer != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEach { Pill(it.title, JewishUi.color(it.category)) }
                    if (s.showParsha) jd.parsha?.let { Pill("פרשת $it", x.shabbat) }
                    if (s.showOmer) jd.omer?.let { Pill("$it לעומר", x.gold) }
                }
            }

            LifeCard {
                zm.zmanim.forEachIndexed { i, z ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val special = z.key in setOf(ZmanKey.CANDLE_LIGHTING, ZmanKey.HAVDALAH, ZmanKey.FAST_BEGINS, ZmanKey.FAST_ENDS)
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(z.label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (special) FontWeight.Bold else FontWeight.Normal,
                                color = when (z.key) {
                                    ZmanKey.CANDLE_LIGHTING, ZmanKey.HAVDALAH -> x.shabbat
                                    ZmanKey.FAST_BEGINS, ZmanKey.FAST_ENDS -> x.fast
                                    else -> MaterialTheme.colorScheme.onSurface
                                })
                            Text(z.method, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val t = z.displayTime(zone)
                        Text(
                            if (t == null) "לא מתרחש" else ltr(Fmt.time(t.toLocalTime())),
                            style = MaterialTheme.typography.titleMedium.merge(NumberStyle),
                        )
                    }
                }
            }

            UpcomingShabbat(s, engine, date)

            Text(
                "הזמנים מחושבים במכשיר, בלי אינטרנט, בספריית KosherJava לפי קווי האורך והרוחב של המקום" +
                    (if (s.zmanim.useElevation) " ולפי הגובה" else " בגובה פני הים") +
                    ". הם נבדקו מול Hebcal, בסטייה של פחות מדקה. זמני \"סוף\" מעוגלים לדקה שלפני, וזמני התחלה לדקה שאחרי. " +
                    "בפועל יש להוסיף מרווח ביטחון ולפעול לפי המנהג והרב המקומי.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (picking) PlacePicker(c, s.placeId, onDismiss = { picking = false })
}

@Composable
private fun UpcomingShabbat(s: app.lifeos.data.AppSettings, engine: JewishCalendarEngine, from: LocalDate) {
    val x = LocalExtra.current
    val zone = s.place.zone
    // Next evening that begins Shabbat or Yom Tov, and the evening it ends.
    val start = remember(from, s.inIsrael) { (0L..8L).map { from.plusDays(it) }.firstOrNull { engine.day(it).restDayTonight } }
    val end = remember(start, s.inIsrael) { start?.let { st -> (1L..4L).map { st.plusDays(it) }.firstOrNull { engine.day(it).havdalahTonight } } }
    if (start == null) return
    val ze = ZmanimEngine(s.zmanim)
    val candle = ze.day(s.place, start, engine.day(start))[ZmanKey.CANDLE_LIGHTING]?.displayTime(zone)
    val havdalah = end?.let { ze.day(s.place, it, engine.day(it))[ZmanKey.HAVDALAH]?.displayTime(zone) }
    val what = engine.day(start.plusDays(1)).let { d ->
        d.events.firstOrNull { it.category == HolidayCategory.YOM_TOV }?.title ?: d.parsha?.let { "שבת פרשת $it" } ?: "שבת"
    }
    LifeCard {
        SectionTitle("הקרוב: $what")
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column {
                Text("הדלקת נרות", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(candle?.let { ltr(Fmt.time(it.toLocalTime())) } ?: "—", style = MaterialTheme.typography.headlineSmall.merge(NumberStyle), color = x.shabbat)
                Text("יום ${Fmt.dayName(start.dayOfWeek)}, ${Fmt.dayMonth(start)}", style = MaterialTheme.typography.bodySmall)
            }
            if (end != null) Column {
                Text("צאת ${if (end.dayOfWeek == java.time.DayOfWeek.SATURDAY) "השבת" else "החג"}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(havdalah?.let { ltr(Fmt.time(it.toLocalTime())) } ?: "—", style = MaterialTheme.typography.headlineSmall.merge(NumberStyle), color = x.shabbat)
                Text("יום ${Fmt.dayName(end.dayOfWeek)}, ${Fmt.dayMonth(end)}", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("הדלקת נרות ${s.zmanim.candleMinutesOverride ?: s.place.candleMinutes} דקות לפני השקיעה (מנהג ${s.place.name}) · צאת שבת: ${s.zmanim.havdalah.label}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Choose a city, or use the device's location. Shared with the settings screen. */
@Composable
fun PlacePicker(c: AppContainer, current: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(if (Places.ABROAD.any { it.id == current }) 1 else 0) }
    var status by remember { mutableStateOf<String?>(null) }
    fun choose(id: String) { c.write { settings.update { it.copy(placeId = id) } }; onDismiss() }
    fun locate() {
        status = "מאתר מיקום…"
        scope.launch {
            val loc = DeviceLocation.current(context)
            if (loc == null) { status = "לא הצלחנו לאתר מיקום. אפשר לבחור עיר מהרשימה."; return@launch }
            val zone = ZoneId.systemDefault().id
            c.write {
                settings.update { it.copy(placeId = "gps", gpsLat = loc.latitude, gpsLon = loc.longitude, gpsElevation = if (loc.hasAltitude()) loc.altitude.coerceAtLeast(0.0) else 0.0, gpsZone = zone) }
            }
            onDismiss()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) locate() else status = "בלי הרשאת מיקום אפשר לבחור עיר מהרשימה."
    }
    FormSheet("מקום לחישוב הזמנים", onDismiss = onDismiss, onSave = onDismiss, saveLabel = "סגירה") {
        OutlinedButton(onClick = { if (DeviceLocation.hasPermission(context)) locate() else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.MyLocation, null); Text("  לפי המיקום שלי")
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Segmented(listOf(0, 1), tab, { if (it == 0) "ישראל" else "חו״ל" }, { tab = it })
        (if (tab == 0) Places.ISRAEL else Places.ABROAD).forEach { p ->
            Row(Modifier.fillMaxWidth().clickable { choose(p.id) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (p.id == current) FontWeight.Bold else FontWeight.Normal,
                    color = if (p.id == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text("נרות ${p.candleMinutes} דק׳", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
