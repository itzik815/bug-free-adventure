package app.myvibe

import app.myvibe.data.WeatherApi
import app.myvibe.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/** Robolectric only for org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DomainTest {
    private val il = ZoneId.of("Asia/Jerusalem")
    private val jerusalem = Place(31.78, 35.22, "ירושלים")
    private fun il(date: String, time: String) = java.time.LocalDateTime.parse("${date}T$time").atZone(il).toEpochSecond()
    private fun resource(name: String) = javaClass.getResource("/$name")!!.readText()

    private fun near(expected: Long, actual: Long, minutes: Int = 3) =
        assertTrue("off by ${(actual - expected) / 60.0} min", abs(expected - actual) <= minutes * 60)

    @Test fun sunTimesMatchPublishedOnes() {
        // Sea-level times for Jerusalem at the solstices.
        val june = Sun.at(il("2026-06-21", "12:00"), 31.78, 35.22)
        near(il("2026-06-21", "05:34"), june.start); near(il("2026-06-21", "19:47"), june.end)
        val dec = Sun.at(il("2026-12-21", "12:00"), 31.78, 35.22)
        near(il("2026-12-21", "06:35"), dec.start); near(il("2026-12-21", "16:39"), dec.end)
        // London, west of its meridian and north.
        val london = ZoneId.of("Europe/London")
        val l = Sun.at(java.time.LocalDateTime.parse("2026-06-21T12:00").atZone(london).toEpochSecond(), 51.51, -0.13)
        near(java.time.LocalDateTime.parse("2026-06-21T04:43").atZone(london).toEpochSecond(), l.start)
        near(java.time.LocalDateTime.parse("2026-06-21T21:21").atZone(london).toEpochSecond(), l.end)
    }

    @Test fun skyIsContinuousEverywhereAllYear() {
        for ((lat, lon) in listOf(31.78 to 35.22, 40.7 to -74.0, -36.8 to 174.8, 21.3 to -157.8, 69.6 to 18.9, 0.0 to 179.9)) {
            var now = il("2026-01-01", "00:00")
            repeat(365 * 8) {
                val s = Sun.at(now, lat, lon)
                assertTrue("$lat,$lon $now $s", now in s.start until s.end && s.progress in 0f..1f)
                assertTrue(VibeEngine.vibe(now, il, Place(lat, lon, ""), null, Choices()).nextChange > now)
                now += 3 * 3600 + 7
            }
        }
    }

    @Test fun moonPhases() {
        // Full moon 2026-12-24 01:28 UTC, new moon 2026-12-09 00:52 UTC.
        assertEquals("ירח מלא", Moon.label(1798075680))
        assertEquals("מולד הירח", Moon.label(1796777520))
    }

    @Test fun dayMovesThroughItsFourParts() {
        fun part(time: String) = VibeEngine.vibe(il("2026-12-23", time), il, jerusalem, null, Choices()).part
        assertEquals(DayPart.NIGHT, part("03:00"))
        assertEquals(DayPart.MORNING, part("06:10"))
        assertEquals(DayPart.MORNING, part("08:30"))
        assertEquals(DayPart.DAY, part("12:00"))
        assertEquals(DayPart.EVENING, part("16:00"))
        assertEquals(DayPart.EVENING, part("17:00"))
        assertEquals(DayPart.NIGHT, part("19:00"))
    }

    @Test fun nextChangeIsExactlyWhereThePartChanges() {
        var now = il("2026-12-23", "00:00")
        repeat(6) {
            val v = VibeEngine.vibe(now, il, jerusalem, null, Choices())
            val before = VibeEngine.vibe(v.nextChange - 1, il, jerusalem, null, Choices())
            assertEquals(v.part, before.part)
            now = v.nextChange
        }
    }

    @Test fun everySceneHasPhotosQuotesAndSongs() {
        val assets = File("src/main/assets")
        Photos.all.forEach { assertTrue(it.asset, File(assets, it.asset).exists()) }
        assertEquals(Photos.all.size, File(assets, "photos").list()!!.size)
        for (p in DayPart.entries) for (c in Condition.entries) assertTrue("$p $c", Photos.of(p, c).size >= 2)
        Mood.entries.forEach { assertTrue(Quotes.of(it).size >= 5); assertTrue(Songs.of(it).size >= 4) }
        Mood.entries.flatMap(Songs::of).forEach { assertTrue(it.title, it.spotifyId.matches(Regex("[A-Za-z0-9]{22}"))) }
    }

    @Test fun choicesChangeOnlyWhatWasAsked() {
        val now = il("2026-12-23", "12:00")
        val a = VibeEngine.vibe(now, il, jerusalem, null, Choices())
        val q = VibeEngine.vibe(now, il, jerusalem, null, Choices(quoteOffset = 1))
        assertNotEquals(a.quote, q.quote); assertEquals(a.photo, q.photo); assertEquals(a.song, q.song)
        assertNotEquals(a.photo, VibeEngine.vibe(now, il, jerusalem, null, Choices(photoOffset = 1)).photo)
        assertNotEquals(a.song, VibeEngine.vibe(now, il, jerusalem, null, Choices(songOffset = 1)).song)
        assertNotEquals("tomorrow brings a new quote", a.quote, VibeEngine.vibe(now + 86_400, il, jerusalem, null, Choices()).quote)
        VibeEngine.vibe(now, il, jerusalem, null, Choices(quoteOffset = Int.MAX_VALUE, photoOffset = -5))
    }


    @Test fun savedForecastAnswersLaterHours() {
        val f = Forecast(1000, listOf(Point(0, 10.0, Condition.CLEAR), Point(3600, 14.0, Condition.RAIN)))
        assertEquals(12.0, f.at(1800)!!.temp, .01)
        assertEquals(Condition.RAIN, f.at(5000)!!.condition)
        assertNull("an expired forecast shows nothing rather than something wrong", f.at(3600 + 3601))
        val v = VibeEngine.vibe(il("2026-12-23", "16:00"), il, jerusalem, f, Choices())
        assertNull(v.temp); assertEquals("שעת הזהב", v.subtitle)
    }

    @Test fun parsesOpenMeteo() {
        val now = 1797897600L + 3600 * 13 + 1000
        val f = WeatherApi.parseOpenMeteo(resource("openmeteo.json"), now)
        assertEquals(13.4, f.at(now)!!.temp, .1); assertEquals(Condition.RAIN, f.at(now)!!.condition)
        assertNotNull(f.at(now + 3 * 86_400))
    }

    @Test fun parsesRealMetNorwayResponse() {
        val first = org.json.JSONObject(resource("met.json")).getJSONObject("properties").getJSONArray("timeseries").getJSONObject(0).getString("time")
        val start = java.time.Instant.parse(first).epochSecond
        val f = WeatherApi.parseMet(resource("met.json"), start)
        assertTrue(f.points.size > 40)
        for (h in 0..100) assertTrue(f.at(start + h * 3600L)!!.temp in -10.0..30.0)
    }

    @Test fun secondServiceStepsInWhenTheFirstIsLimited() {
        val start = org.json.JSONObject(resource("met.json")).getJSONObject("properties").getJSONArray("timeseries").getJSONObject(0).getString("time").let { java.time.Instant.parse(it).epochSecond }
        val asked = mutableListOf<String>()
        val api = WeatherApi { url -> asked += url; if ("open-meteo" in url) throw IOException("HTTP 429") else resource("met.json") }
        assertNotNull(api.forecast(jerusalem, start).at(start))
        assertEquals(2, asked.size)
    }

    @Test(expected = IOException::class) fun bothServicesDown() { WeatherApi { throw IOException("offline") }.forecast(jerusalem, 0) }

    @Test fun weatherCodes() {
        assertEquals(Condition.CLEAR, Condition.fromWmo(1)); assertEquals(Condition.SNOW, Condition.fromWmo(86))
        assertEquals(Condition.RAIN, Condition.fromWmo(81)); assertEquals(Condition.STORM, Condition.fromWmo(95))
        assertEquals(Condition.PARTLY, Condition.fromMet("partlycloudy_night")); assertEquals(Condition.CLEAR, Condition.fromMet("fair_day"))
        assertEquals(Condition.STORM, Condition.fromMet("heavyrainandthunder")); assertEquals(Condition.SNOW, Condition.fromMet("lightsleetshowers_day"))
        assertEquals(Condition.RAIN, Condition.fromMet("lightrain"))
    }
}
