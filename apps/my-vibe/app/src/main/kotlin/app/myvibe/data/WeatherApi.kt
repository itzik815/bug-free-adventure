package app.myvibe.data

import app.myvibe.BuildConfig
import app.myvibe.domain.Condition
import app.myvibe.domain.Forecast
import app.myvibe.domain.Place
import app.myvibe.domain.Point
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

/** Weather without an API key: Open-Meteo, and MET Norway when it is down or over its limit. */
class WeatherApi(private val get: (String) -> String = ::httpGet) {

    fun forecast(place: Place, now: Long): Forecast {
        val first = runCatching {
            parseOpenMeteo(get("https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}&hourly=temperature_2m,weather_code&current=temperature_2m,weather_code&forecast_days=5&timeformat=unixtime"), now)
        }
        return first.getOrElse { cause ->
            try {
                parseMet(get("https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${place.lat}&lon=${place.lon}"), now)
            } catch (e: Exception) {
                throw IOException("Both weather services failed", e).apply { addSuppressed(cause) }
            }
        }
    }

    /** Each hit comes with its region and country, to tell same-named cities apart. */
    fun searchCity(name: String): List<Pair<Place, String>> {
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        val results = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=8&language=he")).optJSONArray("results")
        return results?.objects().orEmpty().map {
            Place.rounded(it.getDouble("latitude"), it.getDouble("longitude"), it.getString("name")) to
                listOf(it.optString("admin1"), it.optString("country")).filter(String::isNotBlank).joinToString(", ")
        }.distinct()
    }

    companion object {
        fun parseOpenMeteo(json: String, now: Long): Forecast {
            val root = JSONObject(json)
            val hourly = root.getJSONObject("hourly")
            val time = hourly.getJSONArray("time")
            val temp = hourly.getJSONArray("temperature_2m")
            val code = hourly.getJSONArray("weather_code")
            val points = (0 until time.length()).filter { !temp.isNull(it) && !code.isNull(it) }
                .map { Point(time.getLong(it), temp.getDouble(it), Condition.fromWmo(code.getInt(it))) }.toMutableList()
            // The live reading is closer to the truth than the hourly value it falls between.
            root.optJSONObject("current")?.let { c ->
                val live = Point(c.getLong("time"), c.getDouble("temperature_2m"), Condition.fromWmo(c.getInt("weather_code")))
                points.removeAll { it.time == live.time }
                points += live
            }
            return finish(points, now)
        }

        fun parseMet(json: String, now: Long): Forecast {
            val series = JSONObject(json).getJSONObject("properties").getJSONArray("timeseries").objects()
            return finish(series.mapNotNull { p ->
                val data = p.getJSONObject("data")
                val next = data.optJSONObject("next_1_hours") ?: data.optJSONObject("next_6_hours") ?: return@mapNotNull null
                Point(
                    Instant.parse(p.getString("time")).epochSecond,
                    data.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature"),
                    Condition.fromMet(next.getJSONObject("summary").getString("symbol_code")),
                )
            }, now)
        }

        private fun finish(points: List<Point>, now: Long): Forecast {
            val kept = points.sortedBy { it.time }.filter { it.time > now - 2 * 3600 && it.time < now + 5 * 86_400 }
            if (kept.isEmpty()) throw IOException("Empty forecast")
            return Forecast(now, kept)
        }

        private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

        private fun httpGet(url: String): String {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "MyVibeWidget/${BuildConfig.VERSION_NAME}")
            try {
                if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
                return c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        }
    }
}
