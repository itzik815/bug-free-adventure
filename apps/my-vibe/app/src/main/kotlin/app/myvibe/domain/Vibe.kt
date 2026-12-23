package app.myvibe.domain

import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

enum class DayPart(val title: String) { MORNING("בוקר"), DAY("יום"), EVENING("ערב"), NIGHT("לילה") }

enum class Mood(val label: String) {
    SUNRISE("התחלה רכה"), ENERGY("אנרגיה טובה"), GOLDEN("רוגע של שקיעה"), STARLIGHT("שקט של לילה"),
    COZY("נעים בפנים"), STORM("עוצמה"), SOFT("רך ושקט"), SNOW("לבן ושלו"),
}

enum class Style(val title: String, val about: String) {
    VIBE("אווירה", "תמונה, מסגרת וקשת"),
    SKY("שמיים", "צבע נקי, בלי תמונה"),
    GLASS("זכוכית", "תמונה מלאה ולוח חלבי"),
    MINIMAL("נקי", "תמונה וטמפרטורה גדולה"),
}

/** The user's choices that affect what is shown. Offsets grow by one with every "show me another". */
data class Choices(
    val style: Style = Style.VIBE,
    val quoteOffset: Int = 0,
    val photoOffset: Int = 0,
    val songOffset: Int = 0,
)

/** Everything there is to show at one moment. The widget and the app both draw exactly this. */
data class Vibe(
    val part: DayPart,
    val condition: Condition,
    val mood: Mood,
    val subtitle: String,
    val temp: Int?,
    val place: String,
    val progress: Float,
    val quote: Quote,
    val song: Song,
    val photo: Photo,
    /** When the scene is due to change to the next part of the day. */
    val nextChange: Long,
) {
    val title get() = part.title

    /** Read aloud by TalkBack, since the widget itself is a picture. */
    val spoken get() = listOfNotNull(
        title, subtitle, temp?.let { "$it מעלות" }, place.ifBlank { null }, quote.text, "שיר מומלץ: ${song.title}, ${song.artist}",
    ).joinToString(". ")
}

object VibeEngine {
    private const val MIN = 60L
    private const val DAWN = 45 * MIN
    private const val MORNING = 150 * MIN
    private const val GOLDEN = 75 * MIN
    private const val DUSK = 40 * MIN

    fun vibe(now: Long, zone: ZoneId, place: Place?, forecast: Forecast?, choices: Choices): Vibe {
        val at = place ?: Place.DEFAULT
        val sky = Sun.at(now, at.lat, at.lon)
        val (part, next) = part(now, sky)
        val weather = forecast?.at(now)
        val condition = weather?.condition ?: Condition.CLEAR
        val mood = mood(part, condition)
        val day = Instant.ofEpochSecond(now).atZone(zone).toLocalDate().toEpochDay()
        return Vibe(
            part = part,
            condition = condition,
            mood = mood,
            subtitle = if (weather == null) partLabel(now, part) else subtitle(now, part, condition),
            temp = weather?.temp?.roundToInt(),
            place = place?.name.orEmpty(),
            progress = when {
                part == DayPart.MORNING && !sky.isDay -> 0f
                part == DayPart.EVENING && !sky.isDay -> 1f
                // Coarse steps, so the picture is redrawn only when the sun has visibly moved.
                else -> (sky.progress * 200).roundToInt() / 200f
            },
            quote = pick(Quotes.of(mood), day, choices.quoteOffset),
            song = pick(Songs.of(mood), day, choices.songOffset),
            photo = pick(Photos.of(part, condition), day, choices.photoOffset),
            nextChange = next,
        )
    }

    private fun <T> pick(from: List<T>, day: Long, offset: Int) = from[Math.floorMod(day + offset, from.size.toLong()).toInt()]

    private fun part(now: Long, sky: SkyClock): Pair<DayPart, Long> {
        if (!sky.isDay) return when {
            now < sky.start + DUSK -> DayPart.EVENING to minOf(sky.start + DUSK, sky.end)
            now >= sky.end - DAWN -> DayPart.MORNING to sky.end
            else -> DayPart.NIGHT to sky.end - DAWN
        }
        // Short winter days keep a real "day" in the middle: neither edge may take over a third of it.
        val third = (sky.end - sky.start) / 3
        val noon = sky.start + minOf(MORNING, third)
        val golden = sky.end - minOf(GOLDEN, third)
        return when {
            now < noon -> DayPart.MORNING to noon
            now < golden -> DayPart.DAY to golden
            else -> DayPart.EVENING to sky.end
        }
    }

    private fun mood(part: DayPart, c: Condition) = when (c) {
        Condition.STORM -> Mood.STORM
        Condition.RAIN -> Mood.COZY
        Condition.SNOW -> Mood.SNOW
        Condition.FOG -> Mood.SOFT
        Condition.CLOUDY -> when (part) {
            DayPart.MORNING, DayPart.DAY -> Mood.SOFT
            DayPart.EVENING -> Mood.GOLDEN
            DayPart.NIGHT -> Mood.STARLIGHT
        }
        else -> when (part) {
            DayPart.MORNING -> Mood.SUNRISE
            DayPart.DAY -> Mood.ENERGY
            DayPart.EVENING -> Mood.GOLDEN
            DayPart.NIGHT -> Mood.STARLIGHT
        }
    }

    private fun partLabel(now: Long, part: DayPart) = when (part) {
        DayPart.MORNING -> "אור ראשון"
        DayPart.DAY -> "אור מלא"
        DayPart.EVENING -> "שעת הזהב"
        DayPart.NIGHT -> Moon.label(now)
    }

    private fun subtitle(now: Long, part: DayPart, c: Condition) = when (c) {
        Condition.CLEAR -> if (part == DayPart.DAY) "בהיר" else partLabel(now, part)
        Condition.PARTLY -> "מעונן חלקית"
        Condition.CLOUDY -> "מעונן"
        Condition.FOG -> "ערפל"
        Condition.RAIN -> "גשם"
        Condition.SNOW -> "שלג"
        Condition.STORM -> "סופת רעמים"
    }
}
