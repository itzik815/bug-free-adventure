package app.lifeos.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lifeos.jewish.DawnOpinion
import app.lifeos.jewish.DayOpinion
import app.lifeos.jewish.HavdalahOpinion
import app.lifeos.jewish.NightfallOpinion
import app.lifeos.jewish.Place
import app.lifeos.jewish.Places
import app.lifeos.jewish.ZmanimSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek

/** How dates are shown in the calendar. */
enum class CalendarMode(val label: String) {
    GREGORIAN("לועזי"),
    HEBREW("עברי"),
    COMBINED("משולב"),
}

enum class ThemeMode(val label: String) { SYSTEM("לפי המכשיר"), LIGHT("בהיר"), DARK("כהה") }

data class JewishReminderPrefs(
    val candleLighting: Boolean = true,
    val candleMinutesBefore: Int = 30,
    val havdalah: Boolean = true,
    val erevChag: Boolean = true,
    /** Hour of day for erev-chag / fast / Rosh Chodesh morning reminders. */
    val morningHour: Int = 9,
    val fasts: Boolean = true,
    val roshChodesh: Boolean = false,
    val personalDates: Boolean = true,
    /** Evening reminder hour for personal dates that begin at sunset (yahrzeit candle etc.). */
    val personalHour: Int = 19,
)

data class AppSettings(
    val userName: String = "",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val calendarMode: CalendarMode = CalendarMode.COMBINED,
    /** Null: follow the selected place. */
    val israelCalendar: Boolean? = null,
    val placeId: String = Places.DEFAULT.id,
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    val gpsElevation: Double = 0.0,
    val gpsZone: String = "Asia/Jerusalem",
    val weekStart: DayOfWeek = DayOfWeek.SUNDAY,
    val hebrewDateAfterSunset: Boolean = true,
    val showParsha: Boolean = true,
    val showOmer: Boolean = true,
    val showNational: Boolean = true,
    val showMinor: Boolean = true,
    val zmanim: ZmanimSettings = ZmanimSettings(),
    val adarYahrzeitInAdar2: Boolean = false,
    val jewishReminders: JewishReminderPrefs = JewishReminderPrefs(),
    val biometricLock: Boolean = false,
    val dailySummary: Boolean = true,
    /** Hold notifications from candle lighting until havdalah. */
    val shabbatQuiet: Boolean = true,
    val deviceCalendar: Boolean = false,
    /** Assistant bubble floating over other apps (needs "display over other apps"). */
    val floatingBubble: Boolean = false,
    val aiServerUrl: String = "",
    val onboarded: Boolean = false,
) {
    val place: Place
        get() = if (placeId == "gps" && gpsLat != null && gpsLon != null)
            Places.fromCoordinates(gpsLat, gpsLon, gpsElevation, gpsZone)
        else Places.byId(placeId) ?: Places.DEFAULT

    val inIsrael: Boolean get() = israelCalendar ?: place.inIsrael
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object K {
        val name = stringPreferencesKey("user_name")
        val theme = stringPreferencesKey("theme")
        val calendarMode = stringPreferencesKey("calendar_mode")
        val region = stringPreferencesKey("region") // "auto" | "israel" | "diaspora"
        val placeId = stringPreferencesKey("place_id")
        val gpsLat = doublePreferencesKey("gps_lat")
        val gpsLon = doublePreferencesKey("gps_lon")
        val gpsElev = doublePreferencesKey("gps_elev")
        val gpsZone = stringPreferencesKey("gps_zone")
        val weekStart = stringPreferencesKey("week_start")
        val afterSunset = booleanPreferencesKey("hebrew_after_sunset")
        val showParsha = booleanPreferencesKey("show_parsha")
        val showOmer = booleanPreferencesKey("show_omer")
        val showNational = booleanPreferencesKey("show_national")
        val showMinor = booleanPreferencesKey("show_minor")
        val dayOpinion = stringPreferencesKey("z_day")
        val dawn = stringPreferencesKey("z_dawn")
        val nightfall = stringPreferencesKey("z_night")
        val havdalah = stringPreferencesKey("z_havdalah")
        val candle = intPreferencesKey("z_candle")
        val elevation = booleanPreferencesKey("z_elevation")
        val adar2 = booleanPreferencesKey("adar2_yahrzeit")
        val rCandle = booleanPreferencesKey("r_candle")
        val rCandleMin = intPreferencesKey("r_candle_min")
        val rHavdalah = booleanPreferencesKey("r_havdalah")
        val rErev = booleanPreferencesKey("r_erev")
        val rMorning = intPreferencesKey("r_morning")
        val rFasts = booleanPreferencesKey("r_fasts")
        val rRoshChodesh = booleanPreferencesKey("r_rc")
        val rPersonal = booleanPreferencesKey("r_personal")
        val rPersonalHour = intPreferencesKey("r_personal_hour")
        val biometric = booleanPreferencesKey("biometric")
        val dailySummary = booleanPreferencesKey("daily_summary")
        val shabbatQuiet = booleanPreferencesKey("shabbat_quiet")
        val floatingBubble = booleanPreferencesKey("floating_bubble")
        val deviceCalendar = booleanPreferencesKey("device_calendar")
        val aiUrl = stringPreferencesKey("ai_url")
        val onboarded = booleanPreferencesKey("onboarded")
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: default

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            userName = p[K.name] ?: d.userName,
            theme = p.enum(K.theme, d.theme),
            calendarMode = p.enum(K.calendarMode, d.calendarMode),
            israelCalendar = when (p[K.region]) { "israel" -> true; "diaspora" -> false; else -> null },
            placeId = p[K.placeId] ?: d.placeId,
            gpsLat = p[K.gpsLat],
            gpsLon = p[K.gpsLon],
            gpsElevation = p[K.gpsElev] ?: 0.0,
            gpsZone = p[K.gpsZone] ?: d.gpsZone,
            weekStart = p[K.weekStart]?.let { DayOfWeek.valueOf(it) } ?: d.weekStart,
            hebrewDateAfterSunset = p[K.afterSunset] ?: d.hebrewDateAfterSunset,
            showParsha = p[K.showParsha] ?: true,
            showOmer = p[K.showOmer] ?: true,
            showNational = p[K.showNational] ?: true,
            showMinor = p[K.showMinor] ?: true,
            zmanim = ZmanimSettings(
                dayOpinion = p.enum(K.dayOpinion, DayOpinion.GRA),
                dawn = p.enum(K.dawn, DawnOpinion.DEG_16_1),
                nightfall = p.enum(K.nightfall, NightfallOpinion.DEG_8_5),
                havdalah = p.enum(K.havdalah, HavdalahOpinion.DEG_8_5),
                candleMinutesOverride = p[K.candle]?.takeIf { it > 0 },
                useElevation = p[K.elevation] ?: false,
            ),
            adarYahrzeitInAdar2 = p[K.adar2] ?: false,
            jewishReminders = JewishReminderPrefs(
                candleLighting = p[K.rCandle] ?: true,
                candleMinutesBefore = p[K.rCandleMin] ?: 30,
                havdalah = p[K.rHavdalah] ?: true,
                erevChag = p[K.rErev] ?: true,
                morningHour = p[K.rMorning] ?: 9,
                fasts = p[K.rFasts] ?: true,
                roshChodesh = p[K.rRoshChodesh] ?: false,
                personalDates = p[K.rPersonal] ?: true,
                personalHour = p[K.rPersonalHour] ?: 19,
            ),
            biometricLock = p[K.biometric] ?: false,
            dailySummary = p[K.dailySummary] ?: true,
            shabbatQuiet = p[K.shabbatQuiet] ?: true,
            floatingBubble = p[K.floatingBubble] ?: false,
            deviceCalendar = p[K.deviceCalendar] ?: false,
            aiServerUrl = p[K.aiUrl] ?: "",
            onboarded = p[K.onboarded] ?: false,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(current())
        context.dataStore.edit { p ->
            p[K.name] = next.userName
            p[K.theme] = next.theme.name
            p[K.calendarMode] = next.calendarMode.name
            p[K.region] = when (next.israelCalendar) { true -> "israel"; false -> "diaspora"; null -> "auto" }
            p[K.placeId] = next.placeId
            next.gpsLat?.let { p[K.gpsLat] = it } ?: p.remove(K.gpsLat)
            next.gpsLon?.let { p[K.gpsLon] = it } ?: p.remove(K.gpsLon)
            p[K.gpsElev] = next.gpsElevation
            p[K.gpsZone] = next.gpsZone
            p[K.weekStart] = next.weekStart.name
            p[K.afterSunset] = next.hebrewDateAfterSunset
            p[K.showParsha] = next.showParsha
            p[K.showOmer] = next.showOmer
            p[K.showNational] = next.showNational
            p[K.showMinor] = next.showMinor
            p[K.dayOpinion] = next.zmanim.dayOpinion.name
            p[K.dawn] = next.zmanim.dawn.name
            p[K.nightfall] = next.zmanim.nightfall.name
            p[K.havdalah] = next.zmanim.havdalah.name
            p[K.candle] = next.zmanim.candleMinutesOverride ?: 0
            p[K.elevation] = next.zmanim.useElevation
            p[K.adar2] = next.adarYahrzeitInAdar2
            p[K.rCandle] = next.jewishReminders.candleLighting
            p[K.rCandleMin] = next.jewishReminders.candleMinutesBefore
            p[K.rHavdalah] = next.jewishReminders.havdalah
            p[K.rErev] = next.jewishReminders.erevChag
            p[K.rMorning] = next.jewishReminders.morningHour
            p[K.rFasts] = next.jewishReminders.fasts
            p[K.rRoshChodesh] = next.jewishReminders.roshChodesh
            p[K.rPersonal] = next.jewishReminders.personalDates
            p[K.rPersonalHour] = next.jewishReminders.personalHour
            p[K.biometric] = next.biometricLock
            p[K.dailySummary] = next.dailySummary
            p[K.shabbatQuiet] = next.shabbatQuiet
            p[K.floatingBubble] = next.floatingBubble
            p[K.deviceCalendar] = next.deviceCalendar
            p[K.aiUrl] = next.aiServerUrl
            p[K.onboarded] = next.onboarded
        }
    }

    suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }
}
