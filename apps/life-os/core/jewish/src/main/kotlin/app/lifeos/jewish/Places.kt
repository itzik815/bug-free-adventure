package app.lifeos.jewish

/**
 * Built-in cities (offline). Coordinates are city centres; elevation in metres.
 * Candle lighting follows the common local custom: Jerusalem 40 minutes, Haifa 30, elsewhere in Israel 20,
 * abroad 18. The user can override it in settings.
 */
object Places {
    private fun il(id: String, name: String, lat: Double, lon: Double, elev: Double, candle: Int = 20) =
        Place(id, name, lat, lon, elev, "Asia/Jerusalem", inIsrael = true, candleMinutes = candle)

    private fun abroad(id: String, name: String, lat: Double, lon: Double, elev: Double, zone: String) =
        Place(id, name, lat, lon, elev, zone, inIsrael = false, candleMinutes = 18)

    val ISRAEL = listOf(
        il("jerusalem", "ירושלים", 31.7683, 35.2137, 754.0, 40),
        il("tel_aviv", "תל אביב–יפו", 32.0853, 34.7818, 10.0),
        il("haifa", "חיפה", 32.7940, 34.9896, 50.0, 30),
        il("beer_sheva", "באר שבע", 31.2520, 34.7915, 280.0),
        il("ashdod", "אשדוד", 31.8014, 34.6435, 20.0),
        il("ashkelon", "אשקלון", 31.6688, 34.5743, 20.0),
        il("rishon", "ראשון לציון", 31.9730, 34.7925, 40.0),
        il("petah_tikva", "פתח תקווה", 32.0840, 34.8878, 50.0),
        il("bnei_brak", "בני ברק", 32.0807, 34.8338, 30.0),
        il("ramat_gan", "רמת גן", 32.0684, 34.8248, 50.0),
        il("holon", "חולון", 32.0158, 34.7874, 30.0),
        il("bat_yam", "בת ים", 32.0171, 34.7454, 20.0),
        il("netanya", "נתניה", 32.3215, 34.8532, 30.0),
        il("herzliya", "הרצליה", 32.1624, 34.8447, 40.0),
        il("kfar_saba", "כפר סבא", 32.1750, 34.9070, 50.0),
        il("raanana", "רעננה", 32.1848, 34.8713, 60.0),
        il("hadera", "חדרה", 32.4340, 34.9196, 20.0),
        il("rehovot", "רחובות", 31.8928, 34.8113, 60.0),
        il("modiin", "מודיעין", 31.8980, 35.0104, 250.0),
        il("modiin_illit", "מודיעין עילית", 31.9330, 35.0430, 300.0),
        il("elad", "אלעד", 32.0520, 34.9510, 150.0),
        il("beit_shemesh", "בית שמש", 31.7470, 34.9881, 300.0),
        il("beitar_illit", "ביתר עילית", 31.6960, 35.1150, 750.0),
        il("maale_adumim", "מעלה אדומים", 31.7770, 35.2980, 450.0),
        il("ariel", "אריאל", 32.1060, 35.1730, 600.0),
        il("safed", "צפת", 32.9646, 35.4960, 900.0),
        il("tiberias", "טבריה", 32.7940, 35.5300, -200.0),
        il("nof_hagalil", "נוף הגליל", 32.7090, 35.3270, 400.0),
        il("afula", "עפולה", 32.6070, 35.2890, 60.0),
        il("nahariya", "נהריה", 33.0070, 35.0940, 20.0),
        il("kiryat_shmona", "קריית שמונה", 33.2073, 35.5697, 150.0),
        il("dimona", "דימונה", 31.0700, 35.0330, 550.0),
        il("eilat", "אילת", 29.5577, 34.9519, 10.0),
    )

    val ABROAD = listOf(
        abroad("new_york", "ניו יורק", 40.7128, -74.0060, 10.0, "America/New_York"),
        abroad("los_angeles", "לוס אנג׳לס", 34.0522, -118.2437, 90.0, "America/Los_Angeles"),
        abroad("miami", "מיאמי", 25.7617, -80.1918, 2.0, "America/New_York"),
        abroad("chicago", "שיקגו", 41.8781, -87.6298, 180.0, "America/Chicago"),
        abroad("toronto", "טורונטו", 43.6532, -79.3832, 76.0, "America/Toronto"),
        abroad("montreal", "מונטריאול", 45.5019, -73.5674, 30.0, "America/Toronto"),
        abroad("london", "לונדון", 51.5074, -0.1278, 11.0, "Europe/London"),
        abroad("manchester", "מנצ׳סטר", 53.4808, -2.2426, 38.0, "Europe/London"),
        abroad("paris", "פריז", 48.8566, 2.3522, 35.0, "Europe/Paris"),
        abroad("antwerp", "אנטוורפן", 51.2194, 4.4025, 10.0, "Europe/Brussels"),
        abroad("moscow", "מוסקבה", 55.7558, 37.6173, 150.0, "Europe/Moscow"),
        abroad("buenos_aires", "בואנוס איירס", -34.6037, -58.3816, 25.0, "America/Argentina/Buenos_Aires"),
        abroad("johannesburg", "יוהנסבורג", -26.2041, 28.0473, 1750.0, "Africa/Johannesburg"),
        abroad("melbourne", "מלבורן", -37.8136, 144.9631, 30.0, "Australia/Melbourne"),
    )

    val ALL = ISRAEL + ABROAD

    val DEFAULT = ISRAEL.first()

    fun byId(id: String): Place? = ALL.firstOrNull { it.id == id }

    /** Rough bounding box: is this point in Israel (for the default calendar and candle custom)? */
    fun looksLikeIsrael(lat: Double, lon: Double) = lat in 29.4..33.4 && lon in 34.2..35.95

    /** A place from the device's location. */
    fun fromCoordinates(lat: Double, lon: Double, elevationM: Double, zoneId: String): Place {
        val israel = looksLikeIsrael(lat, lon)
        return Place(
            "gps", "המיקום שלי", lat, lon, elevationM,
            if (israel) "Asia/Jerusalem" else zoneId, inIsrael = israel, candleMinutes = if (israel) 20 else 18,
        )
    }
}
