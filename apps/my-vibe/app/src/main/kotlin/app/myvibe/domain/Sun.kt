package app.myvibe.domain

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Where the sun (or moon) is right now. Times are epoch seconds, [progress] runs 0..1 along the arc. */
data class SkyClock(val start: Long, val end: Long, val isDay: Boolean, val progress: Float)

/** Sunrise and sunset computed on the device (sunrise equation, good to about a minute or two). */
object Sun {
    private const val DAY = 86_400L
    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI
    private fun mod360(d: Double) = ((d % 360) + 360) % 360

    /** Sunrise to sunset for solar day [n] (days since J2000), or null during polar day/night. */
    private fun day(n: Long, lat: Double, lon: Double): Pair<Long, Long>? {
        val mean = n + 0.0009 - lon / 360
        val m = mod360(357.5291 + 0.98560028 * mean)
        val c = 1.9148 * sin(rad(m)) + 0.02 * sin(rad(2 * m)) + 0.0003 * sin(rad(3 * m))
        val lambda = mod360(m + c + 180 + 102.9372)
        val transit = 2451545.0 + mean + 0.0053 * sin(rad(m)) - 0.0069 * sin(rad(2 * lambda))
        val dec = asin(sin(rad(lambda)) * sin(rad(23.4397)))
        val cosW = (sin(rad(-0.833)) - sin(rad(lat)) * sin(dec)) / (cos(rad(lat)) * cos(dec))
        if (cosW < -1 || cosW > 1) return null
        val half = deg(acos(cosW)) / 360
        return epoch(transit - half) to epoch(transit + half)
    }

    private fun epoch(julian: Double) = ((julian - 2440587.5) * DAY).toLong()

    fun at(now: Long, lat: Double, lon: Double): SkyClock {
        val n = floor(now / DAY.toDouble() + 2440587.5 - 2451545.0 + lon / 360 + 0.5).toLong()
        val days = (n - 1..n + 1).map { day(it, lat, lon) ?: return byLongitude(now, lon) }
        days.firstOrNull { now >= it.first && now < it.second }?.let { return clock(it.first, it.second, true, now) }
        val set = days.map { it.second }.filter { it <= now }.maxOrNull()
        val rise = days.map { it.first }.filter { it > now }.minOrNull()
        return if (set == null || rise == null) byLongitude(now, lon) else clock(set, rise, false, now)
    }

    /** Polar fallback: a plain 06:00-18:00 day in solar time. */
    private fun byLongitude(now: Long, lon: Double): SkyClock {
        val offset = (lon * 240).toLong()
        val midnight = Math.floorDiv(now + offset, DAY) * DAY - offset
        val rise = midnight + DAY / 4
        val set = midnight + DAY * 3 / 4
        return when {
            now < rise -> clock(rise - DAY / 2, rise, false, now)
            now < set -> clock(rise, set, true, now)
            else -> clock(set, set + DAY / 2, false, now)
        }
    }

    private fun clock(a: Long, b: Long, day: Boolean, now: Long) =
        SkyClock(a, b, day, ((now - a).toFloat() / (b - a)).coerceIn(0f, 1f))
}

object Moon {
    private const val SYNODIC = 29.530588853

    /** 0 = new moon, 0.5 = full moon. */
    fun phase(now: Long): Double {
        val days = (now - 947_182_440L) / 86_400.0 // new moon of 2000-01-06 18:14 UTC
        return (((days / SYNODIC) % 1) + 1) % 1
    }

    fun label(now: Long): String {
        val p = phase(now)
        return when {
            p < 0.035 || p > 0.965 -> "מולד הירח"
            p < 0.22 || p > 0.78 -> "סהר דק"
            p in 0.46..0.54 -> "ירח מלא"
            p < 0.28 || p > 0.72 -> "חצי ירח"
            else -> "ירח כמעט מלא"
        }
    }
}
