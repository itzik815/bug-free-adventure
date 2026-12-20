package app.lifeos.jewish

import com.kosherjava.zmanim.ComprehensiveZmanimCalendar
import com.kosherjava.zmanim.util.GeoLocation
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** A place for halachic times. Elevation is only used when [ZmanimSettings.useElevation] is on. */
data class Place(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val elevationM: Double,
    val zoneId: String,
    val inIsrael: Boolean,
    /** Customary minutes between candle lighting and sunset in this city. */
    val candleMinutes: Int,
) {
    val zone: ZoneId get() = ZoneId.of(zoneId)
}

/** Opinion for the length of the halachic day used by Shema/Tefila deadlines. */
enum class DayOpinion(val label: String, val detail: String) {
    GRA("גר״א", "מהנץ החמה עד השקיעה"),
    MGA_72("מגן אברהם, 72 דקות", "מעלות השחר עד צאת הכוכבים, 72 דקות"),
    MGA_16_1("מגן אברהם, 16.1°", "מעלות השחר עד צאת הכוכבים, 16.1 מעלות"),
}

enum class DawnOpinion(val label: String) {
    DEG_16_1("16.1° מתחת לאופק"),
    MIN_72("72 דקות לפני הנץ"),
}

enum class NightfallOpinion(val label: String) {
    DEG_8_5("גאונים, 8.5°"),
    DEG_7_083("שלושה כוכבים בינוניים, 7.083°"),
    DEG_6_45("ר׳ טוקצ׳ינסקי, 6.45°"),
    RABBEINU_TAM_72("רבנו תם, 72 דקות"),
}

/** When Shabbat/Yom Tov ends. */
enum class HavdalahOpinion(val label: String) {
    DEG_8_5("גאונים, 8.5°"),
    DEG_7_083("שלושה כוכבים בינוניים, 7.083°"),
    RABBEINU_TAM_72("רבנו תם, 72 דקות"),
    FIXED_40("40 דקות אחרי השקיעה"),
    FIXED_50("50 דקות אחרי השקיעה"),
}

data class ZmanimSettings(
    val dayOpinion: DayOpinion = DayOpinion.GRA,
    val dawn: DawnOpinion = DawnOpinion.DEG_16_1,
    val nightfall: NightfallOpinion = NightfallOpinion.DEG_8_5,
    val havdalah: HavdalahOpinion = HavdalahOpinion.DEG_8_5,
    /** Null: use the city's custom ([Place.candleMinutes]). */
    val candleMinutesOverride: Int? = null,
    /** Visible (elevation-adjusted) sunrise/sunset instead of sea level. */
    val useElevation: Boolean = false,
)

enum class ZmanKey(val label: String) {
    ALOT("עלות השחר"),
    SUNRISE("הנץ החמה"),
    SOF_SHEMA("סוף זמן קריאת שמע"),
    SOF_TEFILA("סוף זמן תפילה"),
    CHATZOT("חצות היום"),
    MINCHA_GEDOLA("מנחה גדולה"),
    PLAG("פלג המנחה"),
    CANDLE_LIGHTING("הדלקת נרות"),
    SUNSET("שקיעה"),
    TZEIT("צאת הכוכבים"),
    HAVDALAH("צאת השבת והבדלה"),
    FAST_BEGINS("תחילת הצום"),
    FAST_ENDS("סוף הצום"),
}

/** How a time is rounded to the minute for display: deadlines down, start times up (לחומרה). */
enum class Rounding { DOWN, UP, NEAREST }

data class Zman(
    val key: ZmanKey,
    /** Exact computed instant; null when it does not occur that day (polar regions). */
    val time: Instant?,
    val method: String,
    val rounding: Rounding,
    /** Overrides the default label, e.g. "הדלקת נרות (לא לפני)". */
    val label: String = key.label,
) {
    fun displayTime(zone: ZoneId): ZonedDateTime? = time?.let { roundInstant(it, rounding).atZone(zone) }

    companion object {
        fun roundInstant(t: Instant, r: Rounding): Instant {
            val floor = t.truncatedTo(ChronoUnit.MINUTES)
            return when (r) {
                Rounding.DOWN -> floor
                Rounding.UP -> if (floor == t) t else floor.plus(1, ChronoUnit.MINUTES)
                Rounding.NEAREST -> if (Duration.between(floor, t).seconds >= 30) floor.plus(1, ChronoUnit.MINUTES) else floor
            }
        }
    }
}

data class DayZmanim(val date: LocalDate, val place: Place, val zmanim: List<Zman>) {
    operator fun get(key: ZmanKey): Zman? = zmanim.firstOrNull { it.key == key }
}

/** Computes halachic times with KosherJava (NOAA solar algorithm). Offline. */
class ZmanimEngine(private val settings: ZmanimSettings = ZmanimSettings()) {

    fun calendar(place: Place, date: LocalDate): ComprehensiveZmanimCalendar {
        val geo = GeoLocation(
            place.name, place.latitude, place.longitude,
            if (settings.useElevation) place.elevationM else 0.0, place.zone,
        )
        return ComprehensiveZmanimCalendar(geo).apply {
            localDate = date
            isUseElevation = settings.useElevation
            candleLightingOffset = (settings.candleMinutesOverride ?: place.candleMinutes).toDouble()
        }
    }

    fun sunset(place: Place, date: LocalDate): Instant? = calendar(place, date).sunset

    /** The core daily times, plus candle lighting / havdalah / fast times when [day] calls for them. */
    fun day(place: Place, date: LocalDate, day: JewishDay? = null): DayZmanim {
        val c = calendar(place, date)
        val list = ArrayList<Zman>()
        list += Zman(ZmanKey.ALOT, alot(c), settings.dawn.label, Rounding.NEAREST)
        list += Zman(ZmanKey.SUNRISE, c.sunrise, if (settings.useElevation) "הנץ הנראה (לפי גובה)" else "הנץ בגובה פני הים", Rounding.UP)
        list += Zman(ZmanKey.SOF_SHEMA, sofShema(c), settings.dayOpinion.label, Rounding.DOWN)
        list += Zman(ZmanKey.SOF_TEFILA, sofTefila(c), settings.dayOpinion.label, Rounding.DOWN)
        list += Zman(ZmanKey.CHATZOT, c.chatzosHayom, "אמצע היום בין הנץ לשקיעה", Rounding.NEAREST)
        list += Zman(ZmanKey.MINCHA_GEDOLA, c.minchaGedolaGRA, "גר״א", Rounding.UP)
        list += Zman(ZmanKey.PLAG, c.plagHaminchaGRA, "גר״א", Rounding.NEAREST)
        list += Zman(ZmanKey.SUNSET, c.sunset, if (settings.useElevation) "שקיעה נראית (לפי גובה)" else "שקיעה בגובה פני הים", Rounding.DOWN)
        list += Zman(ZmanKey.TZEIT, tzeit(c), settings.nightfall.label, Rounding.UP)

        if (day != null) {
            if (day.restDayTonight) {
                if (day.isRestDay) {
                    // Second day of Yom Tov / Yom Tov after Shabbat: light from an existing flame after nightfall.
                    list += Zman(ZmanKey.CANDLE_LIGHTING, havdalahTime(c), settings.havdalah.label, Rounding.UP, "הדלקת נרות (לא לפני)")
                } else {
                    val minutes = settings.candleMinutesOverride ?: place.candleMinutes
                    list += Zman(ZmanKey.CANDLE_LIGHTING, c.sunset?.minus(Duration.ofMinutes(minutes.toLong())), "$minutes דקות לפני השקיעה", Rounding.DOWN)
                }
            }
            if (day.havdalahTonight) list += Zman(ZmanKey.HAVDALAH, havdalahTime(c), settings.havdalah.label, Rounding.UP)
            fastTimes(place, date, day, c)?.let { list += it }
        }
        return DayZmanim(date, place, list)
    }

    private fun fastTimes(place: Place, date: LocalDate, day: JewishDay, c: ComprehensiveZmanimCalendar): List<Zman>? {
        if (!day.isFast) return null
        val keys = day.events.map { it.key }
        val major = HolidayKey.YOM_KIPPUR in keys || HolidayKey.TISHA_BAV in keys
        val out = ArrayList<Zman>(2)
        if (major) {
            // Began at sunset the evening before.
            val prev = calendar(place, date.minusDays(1))
            out += Zman(ZmanKey.FAST_BEGINS, prev.sunset, "בשקיעה של אתמול", Rounding.DOWN, "תחילת הצום (אתמול)")
        } else {
            out += Zman(ZmanKey.FAST_BEGINS, alot(c), "עלות השחר, ${settings.dawn.label}", Rounding.DOWN)
        }
        if (HolidayKey.YOM_KIPPUR !in keys) {
            out += Zman(ZmanKey.FAST_ENDS, tzeit(c), settings.nightfall.label, Rounding.UP)
        }
        return out
    }

    private fun alot(c: ComprehensiveZmanimCalendar): Instant? = when (settings.dawn) {
        DawnOpinion.DEG_16_1 -> c.alos16Point1Degrees
        DawnOpinion.MIN_72 -> c.alos72Minutes
    }

    private fun sofShema(c: ComprehensiveZmanimCalendar): Instant? = when (settings.dayOpinion) {
        DayOpinion.GRA -> c.sofZmanShmaGRA
        DayOpinion.MGA_72 -> c.sofZmanShmaMGA72Minutes
        DayOpinion.MGA_16_1 -> c.sofZmanShmaMGA16Point1Degrees
    }

    private fun sofTefila(c: ComprehensiveZmanimCalendar): Instant? = when (settings.dayOpinion) {
        DayOpinion.GRA -> c.sofZmanTfilaGRA
        DayOpinion.MGA_72 -> c.sofZmanTfilaMGA72Minutes
        DayOpinion.MGA_16_1 -> c.sofZmanTfilaMGA16Point1Degrees
    }

    private fun tzeit(c: ComprehensiveZmanimCalendar): Instant? = when (settings.nightfall) {
        NightfallOpinion.DEG_8_5 -> c.tzaisGeonim8Point5Degrees
        NightfallOpinion.DEG_7_083 -> c.tzaisGeonim7Point083Degrees
        NightfallOpinion.DEG_6_45 -> c.tzaisGeonim6Point45Degrees
        NightfallOpinion.RABBEINU_TAM_72 -> c.tzais72Minutes
    }

    private fun havdalahTime(c: ComprehensiveZmanimCalendar): Instant? = when (settings.havdalah) {
        HavdalahOpinion.DEG_8_5 -> c.tzaisGeonim8Point5Degrees
        HavdalahOpinion.DEG_7_083 -> c.tzaisGeonim7Point083Degrees
        HavdalahOpinion.RABBEINU_TAM_72 -> c.tzais72Minutes
        HavdalahOpinion.FIXED_40 -> c.sunset?.plus(Duration.ofMinutes(40))
        HavdalahOpinion.FIXED_50 -> c.sunset?.plus(Duration.ofMinutes(50))
    }
}

/**
 * The Hebrew date in effect at an exact moment at a place: after sunset it is already the next Hebrew day.
 */
object HebrewNow {
    fun at(instant: Instant, place: Place, settings: ZmanimSettings = ZmanimSettings()): HebrewDate {
        val local = instant.atZone(place.zone).toLocalDate()
        val sunset = ZmanimEngine(settings).sunset(place, local)
        val afterSunset = sunset != null && !instant.isBefore(sunset)
        return HebrewDate.of(if (afterSunset) local.plusDays(1) else local)
    }

    fun isAfterSunset(instant: Instant, place: Place, settings: ZmanimSettings = ZmanimSettings()): Boolean {
        val local = instant.atZone(place.zone).toLocalDate()
        val sunset = ZmanimEngine(settings).sunset(place, local) ?: return false
        return !instant.isBefore(sunset)
    }
}
