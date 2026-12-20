package app.lifeos.jewish

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar.Parshah
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * Compares every day of 2024–2035, in Israel and diaspora mode, with a snapshot of Hebcal
 * (hebcal.com, fetched 2026-12-20; see src/test/resources/hebcal_events.tsv).
 */
class HolidaysVsHebcalTest {

    private data class Row(val israel: Boolean, val date: LocalDate, val category: String, val title: String)

    private val rows: List<Row> by lazy {
        javaClass.getResourceAsStream("/hebcal_events.tsv")!!.bufferedReader().readLines().filter { it.isNotBlank() }.map {
            val p = it.split('\t')
            Row(p[0] == "IL", LocalDate.parse(p[1]), p[2], p[4])
        }
    }

    /** Hebcal titles we deliberately don't show. */
    private val ignored = listOf(
        "Leil Selichot", "Chag HaBanot", "Rosh Hashana LaBehemot", "Yom HaAliyah School Observance", "Purim Meshulash",
    )

    private fun hebcalToken(title: String): String? {
        if (ignored.any { title.startsWith(it) }) return null
        val t = title.replace('’', '\'')
        Regex("""Chanukah: (\d) Candles?""").matchEntire(t)?.let { return "CANDLES_${it.groupValues[1]}" }
        if (t == "Chanukah: 8th Day") return "CHANUKAH_8"
        if (t.startsWith("Rosh Chodesh ")) return "ROSH_CHODESH"
        if (t.startsWith("Rosh Hashana 5")) return "ROSH_HASHANA_1"
        if (t.contains("(CH''M)") && t.startsWith("Pesach")) return "CHOL_HAMOED_PESACH"
        if (t.contains("(CH''M)") && t.startsWith("Sukkot")) return "CHOL_HAMOED_SUKKOT"
        return when (t) {
            "Erev Pesach" -> "EREV_PESACH"; "Pesach I" -> "PESACH_1"; "Pesach II" -> "PESACH_2"
            "Pesach VII" -> "PESACH_7"; "Pesach VIII" -> "PESACH_8"; "Pesach Sheni" -> "PESACH_SHENI"
            "Lag BaOmer" -> "LAG_BAOMER"; "Erev Shavuot" -> "EREV_SHAVUOT"
            "Shavuot", "Shavuot I" -> "SHAVUOT_1"; "Shavuot II" -> "SHAVUOT_2"
            "Tzom Tammuz" -> "FAST_17_TAMMUZ"; "Erev Tish'a B'Av" -> "EREV_TISHA_BAV"
            "Tish'a B'Av", "Tish'a B'Av (observed)" -> "TISHA_BAV"; "Tu B'Av" -> "TU_BAV"
            "Erev Rosh Hashana" -> "EREV_ROSH_HASHANA"; "Rosh Hashana II" -> "ROSH_HASHANA_2"
            "Tzom Gedaliah" -> "FAST_GEDALIAH"; "Erev Yom Kippur" -> "EREV_YOM_KIPPUR"; "Yom Kippur" -> "YOM_KIPPUR"
            "Erev Sukkot" -> "EREV_SUKKOT"; "Sukkot I" -> "SUKKOT_1"; "Sukkot II" -> "SUKKOT_2"
            "Sukkot VII (Hoshana Raba)" -> "HOSHANA_RABBA"; "Shmini Atzeret" -> "SHMINI_ATZERET"
            "Simchat Torah" -> "SIMCHAT_TORAH"; "Asara B'Tevet" -> "FAST_10_TEVET"; "Tu BiShvat" -> "TU_BISHVAT"
            "Purim Katan" -> "PURIM_KATAN"; "Shushan Purim Katan" -> "SHUSHAN_PURIM_KATAN"
            "Ta'anit Esther" -> "FAST_ESTHER"; "Erev Purim" -> "EREV_PURIM"; "Purim" -> "PURIM"
            "Shushan Purim" -> "SHUSHAN_PURIM"; "Ta'anit Bechorot" -> "TAANIT_BECHOROT"
            "Yom HaShoah" -> "YOM_HASHOAH"; "Yom HaZikaron" -> "YOM_HAZIKARON"; "Yom HaAtzma'ut" -> "YOM_HAATZMAUT"
            "Yom Yerushalayim" -> "YOM_YERUSHALAYIM"; "Yom HaAliyah" -> "YOM_HAALIYAH"; "Herzl Day" -> "HERZL_DAY"
            "Jabotinsky Day" -> "JABOTINSKY_DAY"; "Ben-Gurion Day" -> "BEN_GURION_DAY"
            "Yitzhak Rabin Memorial Day" -> "RABIN_MEMORIAL_DAY"; "Sigd" -> "SIGD"
            "Hebrew Language Day" -> "HEBREW_LANGUAGE_DAY"; "Family Day" -> "FAMILY_DAY"
            "Swords of Iron War Memorial Day" -> "SWORDS_OF_IRON_MEMORIAL_DAY"
            "Shabbat Shekalim" -> "SHABBAT_SHEKALIM"; "Shabbat Zachor" -> "SHABBAT_ZACHOR"; "Shabbat Parah" -> "SHABBAT_PARAH"
            "Shabbat HaChodesh" -> "SHABBAT_HACHODESH"; "Shabbat HaGadol" -> "SHABBAT_HAGADOL"; "Shabbat Shuva" -> "SHABBAT_SHUVA"
            "Shabbat Shirah" -> "SHABBAT_SHIRA"; "Shabbat Chazon" -> "SHABBAT_CHAZON"; "Shabbat Nachamu" -> "SHABBAT_NACHAMU"
            else -> error("unmapped Hebcal title: $title")
        }
    }

    private fun ourTokens(day: JewishDay): Set<String> = day.events.mapNotNull {
        when (it.key) {
            HolidayKey.CHANUKAH -> if (it.number == 8) "CHANUKAH_8" else null
            HolidayKey.CHANUKAH_CANDLES -> "CANDLES_${it.number}"
            else -> it.key.name
        }
    }.toSet()

    /** Hebcal shows these only in its Israel calendar; we show them everywhere (they are Israeli dates). */
    private val israelOnlyInHebcal = setOf(
        "HERZL_DAY", "JABOTINSKY_DAY", "BEN_GURION_DAY", "RABIN_MEMORIAL_DAY", "HEBREW_LANGUAGE_DAY", "FAMILY_DAY",
    )

    private fun compareHolidays(israel: Boolean) {
        val engine = JewishCalendarEngine(israel)
        val expected = rows.filter { it.israel == israel && (it.category == "holiday" || it.category == "roshchodesh") }
            .mapNotNull { r -> hebcalToken(r.title)?.let { r.date to it } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
        val problems = mutableListOf<String>()
        var date = LocalDate.of(2024, 1, 1)
        var checked = 0
        while (date.year <= 2035) {
            var ours = ourTokens(engine.day(date))
            if (!israel) ours = ours - israelOnlyInHebcal
            val theirs = expected[date].orEmpty()
            if (ours != theirs) problems += "$date ${date.dayOfWeek}: ours=${ours - theirs} hebcal=${theirs - ours}"
            date = date.plusDays(1); checked++
        }
        assertTrue(checked > 4000)
        assertTrue(problems.isEmpty(), "${problems.size} mismatches (${if (israel) "Israel" else "diaspora"}):\n" + problems.take(40).joinToString("\n"))
    }

    @Test fun holidaysIsrael() = compareHolidays(true)

    @Test fun holidaysDiaspora() = compareHolidays(false)

    private val parshaByHebcal = mapOf(
        "Bereshit" to Parshah.BERESHIS, "Noach" to Parshah.NOACH, "Lech-Lecha" to Parshah.LECH_LECHA, "Vayera" to Parshah.VAYERA,
        "Chayei Sara" to Parshah.CHAYEI_SARA, "Toldot" to Parshah.TOLDOS, "Vayetzei" to Parshah.VAYETZEI,
        "Vayishlach" to Parshah.VAYISHLACH, "Vayeshev" to Parshah.VAYESHEV, "Miketz" to Parshah.MIKETZ,
        "Vayigash" to Parshah.VAYIGASH, "Vayechi" to Parshah.VAYECHI, "Shemot" to Parshah.SHEMOS, "Vaera" to Parshah.VAERA,
        "Bo" to Parshah.BO, "Beshalach" to Parshah.BESHALACH, "Yitro" to Parshah.YISRO, "Mishpatim" to Parshah.MISHPATIM,
        "Terumah" to Parshah.TERUMAH, "Tetzaveh" to Parshah.TETZAVEH, "Ki Tisa" to Parshah.KI_SISA, "Vayakhel" to Parshah.VAYAKHEL,
        "Pekudei" to Parshah.PEKUDEI, "Vayikra" to Parshah.VAYIKRA, "Tzav" to Parshah.TZAV, "Shmini" to Parshah.SHMINI,
        "Tazria" to Parshah.TAZRIA, "Metzora" to Parshah.METZORA, "Achrei Mot" to Parshah.ACHREI_MOS, "Kedoshim" to Parshah.KEDOSHIM,
        "Emor" to Parshah.EMOR, "Behar" to Parshah.BEHAR, "Bechukotai" to Parshah.BECHUKOSAI, "Bamidbar" to Parshah.BAMIDBAR,
        "Nasso" to Parshah.NASSO, "Beha'alotcha" to Parshah.BEHAALOSCHA, "Sh'lach" to Parshah.SHLACH, "Korach" to Parshah.KORACH,
        "Chukat" to Parshah.CHUKAS, "Balak" to Parshah.BALAK, "Pinchas" to Parshah.PINCHAS, "Matot" to Parshah.MATOS,
        "Masei" to Parshah.MASEI, "Devarim" to Parshah.DEVARIM, "Vaetchanan" to Parshah.VAESCHANAN, "Eikev" to Parshah.EIKEV,
        "Re'eh" to Parshah.REEH, "Shoftim" to Parshah.SHOFTIM, "Ki Teitzei" to Parshah.KI_SEITZEI, "Ki Tavo" to Parshah.KI_SAVO,
        "Nitzavim" to Parshah.NITZAVIM, "Vayeilech" to Parshah.VAYEILECH, "Ha'azinu" to Parshah.HAAZINU,
        "Vayakhel-Pekudei" to Parshah.VAYAKHEL_PEKUDEI, "Tazria-Metzora" to Parshah.TAZRIA_METZORA,
        "Achrei Mot-Kedoshim" to Parshah.ACHREI_MOS_KEDOSHIM, "Behar-Bechukotai" to Parshah.BEHAR_BECHUKOSAI,
        "Chukat-Balak" to Parshah.CHUKAS_BALAK, "Matot-Masei" to Parshah.MATOS_MASEI, "Nitzavim-Vayeilech" to Parshah.NITZAVIM_VAYEILECH,
    )

    private fun compareParsha(israel: Boolean) {
        val engine = JewishCalendarEngine(israel)
        val expected = rows.filter { it.israel == israel && it.category == "parashat" }
            .associate { it.date to JewishCalendarEngine.parshaName(parshaByHebcal.getValue(it.title.removePrefix("Parashat ").replace('’', '\''))) }
        var date = LocalDate.of(2024, 1, 6) // a Saturday
        var count = 0
        while (date.year <= 2035) {
            assertEquals(expected[date], engine.day(date).parsha, "parsha on $date (${if (israel) "IL" else "diaspora"})")
            date = date.plusWeeks(1); count++
        }
        assertTrue(count > 600)
    }

    @Test fun parshaIsrael() = compareParsha(true)

    @Test fun parshaDiaspora() = compareParsha(false)

    @Test fun omer() {
        for (israel in listOf(true, false)) {
            val engine = JewishCalendarEngine(israel)
            val expected = rows.filter { it.israel == israel && it.category == "omer" }
                .associate { it.date to Regex("""^(\d+)""").find(it.title)!!.groupValues[1].toInt() }
            assertTrue(expected.size > 500)
            var date = LocalDate.of(2024, 1, 1)
            while (date.year <= 2035) {
                assertEquals(expected[date], engine.day(date).omer, "omer on $date")
                date = date.plusDays(1)
            }
        }
    }
}
