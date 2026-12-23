package app.myvibe.domain

enum class Condition { CLEAR, PARTLY, CLOUDY, FOG, RAIN, SNOW, STORM;
    companion object {
        /** WMO weather codes, as used by Open-Meteo. */
        fun fromWmo(code: Int) = when (code) {
            0, 1 -> CLEAR
            2 -> PARTLY
            45, 48 -> FOG
            in 51..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> STORM
            else -> CLOUDY
        }

        /** Symbol names used by MET Norway, e.g. "partlycloudy_night". */
        fun fromMet(symbol: String): Condition {
            val s = symbol.substringBefore('_')
            return when {
                "thunder" in s -> STORM
                "snow" in s || "sleet" in s -> SNOW
                "rain" in s -> RAIN
                s == "fog" -> FOG
                s == "clearsky" || s == "fair" -> CLEAR
                s == "partlycloudy" -> PARTLY
                else -> CLOUDY
            }
        }
    }
}

data class Point(val time: Long, val temp: Double, val condition: Condition)

/** What the sky is doing at one moment. */
data class Weather(val temp: Double, val condition: Condition)

/** A saved forecast. It keeps answering "what is it like now?" for days without a connection. */
data class Forecast(val fetchedAt: Long, val points: List<Point>) {
    fun at(now: Long): Weather? {
        val i = points.indexOfLast { it.time <= now }
        if (i < 0) return points.firstOrNull()?.takeIf { it.time - now < 3600 }?.let { Weather(it.temp, it.condition) }
        val a = points[i]
        val b = points.getOrNull(i + 1)
            ?: return if (now - a.time <= 3600) Weather(a.temp, a.condition) else null
        val t = (now - a.time).toDouble() / (b.time - a.time)
        return Weather(a.temp + (b.temp - a.temp) * t, a.condition)
    }
}

/** Coordinates are rounded to ~1 km before they are stored or sent anywhere. */
data class Place(val lat: Double, val lon: Double, val name: String) {
    companion object {
        fun rounded(lat: Double, lon: Double, name: String) =
            Place(Math.round(lat * 100) / 100.0, Math.round(lon * 100) / 100.0, name)

        /** Only used for sun times until a real location is known. */
        val DEFAULT = Place(31.78, 35.22, "")
    }
}
