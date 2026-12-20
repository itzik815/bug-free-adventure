package app.lifeos.jewish

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

class ZmanimVsHebcalTest {

    /** Hebcal key → how we compute the same opinion. */
    private val opinions: Map<String, Pair<ZmanimSettings, ZmanKey>> = mapOf(
        "alotHaShachar" to (ZmanimSettings(dawn = DawnOpinion.DEG_16_1) to ZmanKey.ALOT),
        "sunrise" to (ZmanimSettings() to ZmanKey.SUNRISE),
        "sofZmanShma" to (ZmanimSettings(dayOpinion = DayOpinion.GRA) to ZmanKey.SOF_SHEMA),
        "sofZmanShmaMGA" to (ZmanimSettings(dayOpinion = DayOpinion.MGA_72) to ZmanKey.SOF_SHEMA),
        "sofZmanShmaMGA16Point1" to (ZmanimSettings(dayOpinion = DayOpinion.MGA_16_1) to ZmanKey.SOF_SHEMA),
        "sofZmanTfilla" to (ZmanimSettings(dayOpinion = DayOpinion.GRA) to ZmanKey.SOF_TEFILA),
        "sofZmanTfillaMGA" to (ZmanimSettings(dayOpinion = DayOpinion.MGA_72) to ZmanKey.SOF_TEFILA),
        "sofZmanTfillaMGA16Point1" to (ZmanimSettings(dayOpinion = DayOpinion.MGA_16_1) to ZmanKey.SOF_TEFILA),
        "chatzot" to (ZmanimSettings() to ZmanKey.CHATZOT),
        "sunset" to (ZmanimSettings() to ZmanKey.SUNSET),
        "tzeit7083deg" to (ZmanimSettings(nightfall = NightfallOpinion.DEG_7_083) to ZmanKey.TZEIT),
        "tzeit85deg" to (ZmanimSettings(nightfall = NightfallOpinion.DEG_8_5) to ZmanKey.TZEIT),
        "tzeit72min" to (ZmanimSettings(nightfall = NightfallOpinion.RABBEINU_TAM_72) to ZmanKey.TZEIT),
    )

    @Test
    fun matchesHebcalWithinAMinute() {
        val lines = javaClass.getResourceAsStream("/hebcal_zmanim.tsv")!!.bufferedReader().readLines().filter { it.isNotBlank() }
        assertTrue(lines.size >= 700)
        var worst = Duration.ZERO
        for (line in lines) {
            val (name, lat, lon, tz, date, key, iso) = line.split('\t')
            val place = Place(name, name, lat.toDouble(), lon.toDouble(), 0.0, tz, inIsrael = tz == "Asia/Jerusalem", candleMinutes = 18)
            val (settings, ours) = opinions.getValue(key)
            val z = ZmanimEngine(settings).day(place, LocalDate.parse(date))[ours]!!
            if (iso == "None") { assertNull(z.time, "$name $date $key should not occur"); continue }
            val expected = OffsetDateTime.parse(iso)
            val diff = Duration.between(expected.toInstant(), z.time).abs()
            if (diff > worst) worst = diff
            assertTrue(diff <= Duration.ofSeconds(60), "$name $date $key: ours=${z.time} hebcal=$expected")
            // The displayed local time uses the right UTC offset (DST) for that date.
            assertEquals(expected.offset, z.displayTime(place.zone)!!.offset, "$name $date offset")
        }
        println("worst difference vs Hebcal: $worst")
    }

    private operator fun <T> List<T>.component6() = this[5]
    private operator fun <T> List<T>.component7() = this[6]
}

class DatesTest {
    private val jerusalem = Places.byId("jerusalem")!!

    @Test
    fun conversionsIncludingLeapYears() {
        assertEquals(HebrewDate(5784, HebrewDate.ADAR_II, 14), HebrewDate.of(LocalDate.of(2024, 3, 24)))
        assertEquals(HebrewDate(5784, HebrewDate.ADAR, 1), HebrewDate.of(LocalDate.of(2024, 2, 10))) // Adar I
        assertEquals(HebrewDate(5784, HebrewDate.TISHREI, 22), HebrewDate.of(LocalDate.of(2023, 10, 7)))
        assertEquals(HebrewDate(5787, HebrewDate.TEVET, 10), HebrewDate.of(LocalDate.of(2026, 12, 20)))
        assertTrue(HebrewDate.isLeapYear(5784)); assertFalse(HebrewDate.isLeapYear(5785)); assertTrue(HebrewDate.isLeapYear(5787))
        assertEquals(LocalDate.of(2026, 9, 12), HebrewDate(5787, HebrewDate.TISHREI, 1).toLocalDate())
        // Round trip over 30 years.
        var d = LocalDate.of(2010, 1, 1)
        while (d.year < 2040) { assertEquals(d, HebrewDate.of(d).toLocalDate()); d = d.plusDays(1) }
    }

    @Test
    fun formatting() {
        assertEquals("י״ד באדר ב׳ תשפ״ד", HebrewFormat.full(HebrewDate(5784, HebrewDate.ADAR_II, 14)))
        assertEquals("א׳ באדר א׳ תשפ״ד", HebrewFormat.full(HebrewDate(5784, HebrewDate.ADAR, 1)))
        assertEquals("ט״ו בשבט תשפ״ו", HebrewFormat.full(HebrewDate(5786, HebrewDate.SHEVAT, 15)))
        assertEquals("ט״ז בחשוון", HebrewFormat.dayMonth(HebrewDate(5787, HebrewDate.CHESHVAN, 16)))
        assertEquals("טו", HebrewFormat.numberPlain(15))
        assertEquals("ל׳", HebrewFormat.number(30))
    }

    @Test
    fun hebrewDateChangesAtSunset() {
        // Hebcal: 2024-03-24 before sunset = 14 Adar II, after sunset = 15 Adar II.
        val zone = ZoneId.of("Asia/Jerusalem")
        val sunset = ZmanimEngine().sunset(jerusalem, LocalDate.of(2024, 3, 24))!!
        val before = sunset.minusSeconds(60)
        val after = sunset.plusSeconds(1)
        assertEquals(HebrewDate(5784, HebrewDate.ADAR_II, 14), HebrewNow.at(before, jerusalem))
        assertEquals(HebrewDate(5784, HebrewDate.ADAR_II, 15), HebrewNow.at(after, jerusalem))
        assertEquals(HebrewDate(5784, HebrewDate.ADAR_II, 15),
            HebrewNow.at(LocalDateTime.of(2024, 3, 24, 23, 30).atZone(zone).toInstant(), jerusalem))
        assertEquals(HebrewDate(5784, HebrewDate.ADAR_II, 15),
            HebrewNow.at(LocalDateTime.of(2024, 3, 25, 0, 30).atZone(zone).toInstant(), jerusalem))
    }

    @Test
    fun shabbatTimesJerusalem() {
        // Friday 2026-03-27 (first day of Israeli summer time): candles 40 minutes before sunset.
        val engine = JewishCalendarEngine(true)
        val zm = ZmanimEngine()
        val fri = LocalDate.of(2026, 3, 27)
        val z = zm.day(jerusalem, fri, engine.day(fri))
        val candles = z[ZmanKey.CANDLE_LIGHTING]!!.displayTime(jerusalem.zone)!!
        val sunset = z[ZmanKey.SUNSET]!!.time!!
        assertEquals(Duration.ofMinutes(40), Duration.between(z[ZmanKey.CANDLE_LIGHTING]!!.time, sunset))
        assertEquals(3, candles.offset.totalSeconds / 3600) // IDT
        assertEquals(18, candles.hour) // 18:15
        assertNull(z[ZmanKey.HAVDALAH])
        val sat = fri.plusDays(1)
        val zs = zm.day(jerusalem, sat, engine.day(sat))
        assertNotNull(zs[ZmanKey.HAVDALAH])
        assertNull(zs[ZmanKey.CANDLE_LIGHTING])
    }

    @Test
    fun yomTovAfterShabbatLightsAfterNightfall() {
        // 2027: Shavuot (Israel) on Shabbat? Use Rosh Hashana 5787: Sat 12 Sep 2026 → Sun 13 Sep.
        val engine = JewishCalendarEngine(true)
        val sat = LocalDate.of(2026, 9, 12)
        val day = engine.day(sat)
        assertTrue(day.isRestDay && day.restDayTonight && !day.havdalahTonight)
        val z = ZmanimEngine().day(jerusalem, sat, day)
        assertEquals("הדלקת נרות (לא לפני)", z[ZmanKey.CANDLE_LIGHTING]!!.label)
        assertTrue(z[ZmanKey.CANDLE_LIGHTING]!!.time!!.isAfter(z[ZmanKey.SUNSET]!!.time))
        assertTrue(engine.day(sat.plusDays(1)).havdalahTonight)
    }

    @Test
    fun fastTimes() {
        val engine = JewishCalendarEngine(true)
        val zm = ZmanimEngine()
        val tevet = LocalDate.of(2026, 12, 20) // Asara B'Tevet
        val z = zm.day(jerusalem, tevet, engine.day(tevet))
        assertEquals(z[ZmanKey.ALOT]!!.time, z[ZmanKey.FAST_BEGINS]!!.time)
        assertEquals(z[ZmanKey.TZEIT]!!.time, z[ZmanKey.FAST_ENDS]!!.time)
        val av = LocalDate.of(2026, 7, 23) // Tisha B'Av
        val za = zm.day(jerusalem, av, engine.day(av))
        assertEquals(zm.sunset(jerusalem, av.minusDays(1)), za[ZmanKey.FAST_BEGINS]!!.time)
    }

    @Test
    fun rounding() {
        val t = java.time.Instant.parse("2026-01-01T10:00:20Z")
        assertEquals(java.time.Instant.parse("2026-01-01T10:00:00Z"), Zman.roundInstant(t, Rounding.DOWN))
        assertEquals(java.time.Instant.parse("2026-01-01T10:01:00Z"), Zman.roundInstant(t, Rounding.UP))
        assertEquals(java.time.Instant.parse("2026-01-01T10:00:00Z"), Zman.roundInstant(t, Rounding.NEAREST))
        val exact = java.time.Instant.parse("2026-01-01T10:00:00Z")
        assertEquals(exact, Zman.roundInstant(exact, Rounding.UP))
    }
}

class AnniversaryVsHebcalTest {
    @Test
    fun matchesHebcal() {
        val lines = javaClass.getResourceAsStream("/hebcal_anniv.tsv")!!.bufferedReader().readLines().filter { it.isNotBlank() }
        assertTrue(lines.size > 200)
        for (line in lines) {
            val p = line.split('\t')
            val kind = if (p[0] == "Yahrzeit") AnniversaryKind.YAHRZEIT else AnniversaryKind.BIRTHDAY
            val original = Anniversaries.hebrewDateOf(LocalDate.parse(p[1]), afterSunset = false)
            val expected = LocalDate.parse(p[3])
            val year = HebrewDate.of(expected).year
            assertEquals(expected, Anniversaries.occurrence(kind, original, year), "$line")
        }
    }

    @Test
    fun afterSunsetMovesToNextHebrewDay() {
        // Died the evening of 2023-10-07 → 23 Tishrei 5784.
        assertEquals(HebrewDate(5784, HebrewDate.TISHREI, 23), Anniversaries.hebrewDateOf(LocalDate.of(2023, 10, 7), true))
    }

    @Test
    fun nextOccurrence() {
        val born = HebrewDate(5750, HebrewDate.NISAN, 1)
        val next = Anniversaries.next(AnniversaryKind.BIRTHDAY, born, LocalDate.of(2026, 12, 20))!!
        assertEquals(HebrewDate(5787, HebrewDate.NISAN, 1), HebrewDate.of(next))
        assertEquals(37, Anniversaries.count(born, 5787))
    }
}
