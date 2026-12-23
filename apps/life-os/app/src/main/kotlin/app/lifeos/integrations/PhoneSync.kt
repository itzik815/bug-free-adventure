package app.lifeos.integrations

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import app.lifeos.data.EventEntity
import app.lifeos.data.LifeDatabase
import app.lifeos.data.PersonalDateEntity
import app.lifeos.data.PersonalDateKind
import app.lifeos.jewish.Anniversaries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone

private fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

/**
 * Copies LIFE OS events into a calendar on the phone (for example the Google account's calendar), so they
 * show in Google Calendar on every device. One-way: LIFE OS is the source; edits are made in LIFE OS.
 * The id mapping lives in SharedPreferences so no database migration is needed.
 */
object PhoneCalendarSync {
    data class WritableCalendar(val id: Long, val name: String, val account: String)

    private const val PREFS = "phone_calendar_sync"
    private val lock = Mutex()
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasPermission(c: Context) = c.granted(Manifest.permission.WRITE_CALENDAR) && c.granted(Manifest.permission.READ_CALENDAR)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false) && calendarId(c) > 0
    fun calendarId(c: Context) = prefs(c).getLong("calendar", -1)
    fun calendarName(c: Context) = prefs(c).getString("calendar_name", "").orEmpty()

    fun enable(c: Context, cal: WritableCalendar) =
        prefs(c).edit().putBoolean("enabled", true).putLong("calendar", cal.id).putString("calendar_name", "${cal.name} (${cal.account})").apply()

    fun disable(c: Context) = prefs(c).edit().putBoolean("enabled", false).apply()

    /** Phone-calendar event ids that LIFE OS itself wrote (hidden from the "phone events" overlay so nothing shows twice). */
    fun exportedIds(c: Context): Set<Long> = written(prefs(c).all).values.toSet()

    /**
     * "e<LIFE OS event id>" → phone calendar event id. Only "e" + digits with a number value: other settings in
     * the same file ("enabled") also start with "e", and reading one as a number crashed the app (1.4.0–1.5.2).
     */
    internal fun written(all: Map<String, *>): Map<String, Long> =
        all.entries.mapNotNull { (k, v) -> if (EVENT_KEY.matches(k) && v is Long && v > 0) k to v else null }.toMap()
    private val EVENT_KEY = Regex("""e\d+""")

    suspend fun writableCalendars(c: Context): List<WritableCalendar> = withContext(Dispatchers.IO) {
        if (!hasPermission(c)) return@withContext emptyList()
        val out = ArrayList<WritableCalendar>()
        runCatching {
            c.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME),
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${CalendarContract.Calendars.VISIBLE} = 1",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), null,
            )?.use { cur -> while (cur.moveToNext()) out += WritableCalendar(cur.getLong(0), cur.getString(1).orEmpty(), cur.getString(2).orEmpty()) }
        }
        out
    }

    internal fun values(e: EventEntity, calendarId: Long) = ContentValues().apply {
        put(CalendarContract.Events.CALENDAR_ID, calendarId)
        put(CalendarContract.Events.TITLE, e.title)
        put(CalendarContract.Events.EVENT_LOCATION, e.location)
        put(CalendarContract.Events.DESCRIPTION, listOf(e.notes, "נוצר ב-LIFE OS").filter { it.isNotBlank() }.joinToString("\n"))
        if (e.allDay) {
            // All-day events must be stored at UTC midnight.
            val day = java.time.Instant.ofEpochMilli(e.startMillis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            val endDay = java.time.Instant.ofEpochMilli(maxOf(e.endMillis - 1, e.startMillis)).atZone(java.time.ZoneId.systemDefault()).toLocalDate().plusDays(1)
            put(CalendarContract.Events.DTSTART, day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            put(CalendarContract.Events.DTEND, endDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
            put(CalendarContract.Events.ALL_DAY, 1)
        } else {
            put(CalendarContract.Events.DTSTART, e.startMillis)
            put(CalendarContract.Events.DTEND, maxOf(e.endMillis, e.startMillis))
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.ALL_DAY, 0)
        }
    }

    /** Brings the phone calendar in line with LIFE OS: adds new events, updates changed ones, removes deleted ones. */
    suspend fun sync(c: Context, db: LifeDatabase): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!enabled(c) || !hasPermission(c)) return@withContext 0
            val cal = calendarId(c)
            val p = prefs(c)
            val from = System.currentTimeMillis() - 30L * 86_400_000
            val events = db.events().inRangeNow(from, Long.MAX_VALUE / 2)
            val cr = c.contentResolver
            val edit = p.edit()
            var n = 0
            val keep = HashSet<String>()
            val stored = written(p.all)
            for (e in events) {
                val key = "e${e.id}"; keep += key
                val v = values(e, cal)
                val existing = stored[key] ?: -1L
                val updated = existing > 0 && runCatching {
                    cr.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existing), v, null, null) > 0
                }.getOrDefault(false)
                if (!updated) {
                    val uri = runCatching { cr.insert(CalendarContract.Events.CONTENT_URI, v) }.getOrNull()
                    uri?.lastPathSegment?.toLongOrNull()?.let { edit.putLong(key, it); n++ }
                }
            }
            // Events deleted in LIFE OS (or older than the window) are removed from the phone calendar.
            for ((key, id) in stored.filterKeys { it !in keep }) {
                val stillExists = key.drop(1).toLongOrNull()?.let { db.events().get(it) } != null
                if (!stillExists && id > 0) runCatching { cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null) }
                edit.remove(key)
            }
            edit.apply()
            n
        }
    }
}

/** Imports birthdays saved on contacts (Google Contacts included) as personal dates with a Hebrew date. */
object ContactBirthdays {
    data class Found(val name: String, val date: LocalDate)
    data class Result(val added: Int, val existing: Int, val noYear: Int)

    fun hasPermission(c: Context) = c.granted(Manifest.permission.READ_CONTACTS)

    /** Contacts store "yyyy-MM-dd", sometimes with a time; "--MM-dd" means the year is unknown. */
    internal fun parse(raw: String?): LocalDate? {
        val s = raw?.trim().orEmpty()
        if (s.startsWith("--")) return null
        return runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
            ?: Regex("""^(\d{1,2})[./](\d{1,2})[./](\d{4})$""").find(s)?.destructured?.let { (d, m, y) ->
                runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
            }
    }

    private suspend fun read(c: Context): Pair<List<Found>, Int> = withContext(Dispatchers.IO) {
        val ev = ContactsContract.CommonDataKinds.Event::class.java
        val out = ArrayList<Found>(); var noYear = 0
        runCatching {
            c.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data.DISPLAY_NAME, ContactsContract.CommonDataKinds.Event.START_DATE),
                "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.Event.TYPE} = ?",
                arrayOf(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString()), null,
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val name = cur.getString(0)?.trim().orEmpty()
                    val d = parse(cur.getString(1))
                    if (name.isEmpty()) continue
                    if (d == null || d.year < 1900) noYear++ else out += Found(name, d)
                }
            }
        }
        out.distinctBy { it.name } to noYear
    }

    suspend fun import(c: Context, db: LifeDatabase): Result {
        val (found, noYear) = read(c)
        val known = db.personalDates().allNow().filter { it.kind == PersonalDateKind.BIRTHDAY }.map { it.name.trim() }.toMutableSet()
        var added = 0; var existing = 0
        for (f in found) {
            if (!known.add(f.name)) { existing++; continue }
            val h = Anniversaries.hebrewDateOf(f.date, false)
            db.personalDates().insert(PersonalDateEntity(
                kind = PersonalDateKind.BIRTHDAY, name = f.name, gregorianDate = f.date.toEpochDay(), afterSunset = false,
                hebrewYear = h.year, hebrewMonth = h.month, hebrewDay = h.day, notes = "יובא מאנשי הקשר",
            ))
            added++
        }
        return Result(added, existing, noYear)
    }
}
