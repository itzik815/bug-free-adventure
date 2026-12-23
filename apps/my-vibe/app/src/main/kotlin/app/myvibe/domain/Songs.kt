package app.myvibe.domain

/** [query] finds the song in apps other than Spotify. Every Spotify id was checked against the catalogue. */
data class Song(val title: String, val artist: String, val spotifyId: String, val query: String = "$title $artist")

object Songs {
    private val morningMood = Song("בוקר", "אדוורד גריג", "58qWLnRZc6McLaLQx0zU7e", "Grieg Morning Mood")
    private val modeAni = Song("מודה אני", "עומר אדם", "20z2ZtTIXxpUocIuMh5j7m")
    private val spring = Song("האביב", "ויוואלדי · יצחק פרלמן", "3RUBMVfbweULyfoVMXTOLV", "Vivaldi Spring Allegro Itzhak Perlman")
    private val arabesque = Song("ערבסקה מס׳ 1", "דביסי", "1SnTPXM1qsuPeEiiCUBbbY", "Debussy Arabesque No. 1")
    private val halev = Song("הלב שלי", "ישי ריבו", "7Ck421SAROdN0Q6RXMbic7")
    private val hornpipe = Song("מוזיקת המים", "הנדל", "5pjbdjby5FdI4rsBOFHFWE", "Handel Water Music Hornpipe")
    private val sibat = Song("סיבת הסיבות", "ישי ריבו", "6sADtPKtORAMZP3GQhOsHv")
    private val danube = Song("הדנובה הכחולה", "יוהאן שטראוס", "5LYAuItJcXH06adHkebOmf", "Strauss The Blue Danube")
    private val autumn = Song("הסתיו", "ויוואלדי", "7d20u6lKFtjLVNW9nhJAsL", "Vivaldi Autumn Allegro")
    private val river = Song("River Flows in You", "Yiruma", "2agBDIr9MYDUducQPC1sFU")
    private val lashuv = Song("לשוב הביתה", "ישי ריבו", "2Czxbj3gIpphzY8VQAXKYZ")
    private val swan = Song("הברבור", "סן-סאנס · פאבלו קזאלס", "0GivHTRVknYqgAuSDaV9wO", "Saint-Saens The Swan Casals")
    private val air = Song("אריה על מיתר סול", "באך", "0mD1a7haZKdX9I0oPywrMb", "Bach Air on the G String Hauser")
    private val dreaming = Song("חלימה", "שומאן · הורוביץ", "4Y8VBP60AtyFbafxvdzSk4", "Schumann Traumerei Horowitz")
    private val clair = Song("אור ירח", "דביסי", "5u5aVJKjSMJr4zesMPz7bL", "Debussy Clair de Lune")
    private val nocturne = Song("נוקטורן אופ׳ 9 מס׳ 2", "שופן", "61YM5SkqqeUjIBL7It56cs", "Chopin Nocturne Op 9 No 2")
    private val weightless = Song("Weightless", "Marconi Union", "6kkwzB6hXLIONkEk9JciA6")
    private val gymno = Song("ז׳ימנופדי מס׳ 1", "אריק סאטי", "5NGtFXVpXSvwunEIGeviY3", "Satie Gymnopedie No 1")
    private val comptine = Song("Comptine d'un autre été", "Yann Tiersen", "2Sip5aLeiVEzvOIYbqIOPR")
    private val cello = Song("סוויטה לצ׳לו מס׳ 1", "באך · יו-יו מה", "17i5jLpzndlQhbS4SrTd0B", "Bach Cello Suite 1 Prelude Yo-Yo Ma")
    private val ahat = Song("אחת ולתמיד", "ישי ריבו", "3bgNXXL7TjlBDOl36wLWHk")
    private val summer = Song("הקיץ – הסערה", "ויוואלדי · יצחק פרלמן", "57ctGLtp2RlKv5SHDn8i6f", "Vivaldi Summer Presto Itzhak Perlman")
    private val king = Song("בהיכל מלך ההרים", "אדוורד גריג", "14Qcrx6Dfjvcj0H8oV8oUW", "Grieg In the Hall of the Mountain King")
    private val habria = Song("הבריאה", "אברהם פריד", "3EhxplO0JmTW0wBfAvHQ9F")

    fun of(mood: Mood) = when (mood) {
        Mood.SUNRISE -> listOf(morningMood, modeAni, spring, arabesque, halev)
        Mood.ENERGY -> listOf(sibat, hornpipe, spring, danube, autumn)
        Mood.GOLDEN -> listOf(lashuv, river, swan, air, dreaming)
        Mood.STARLIGHT -> listOf(clair, nocturne, weightless, gymno, dreaming)
        Mood.COZY -> listOf(comptine, cello, ahat, gymno, river)
        Mood.STORM -> listOf(summer, king, habria, cello)
        Mood.SOFT -> listOf(arabesque, halev, air, weightless)
        Mood.SNOW -> listOf(swan, clair, comptine, dreaming)
    }
}
