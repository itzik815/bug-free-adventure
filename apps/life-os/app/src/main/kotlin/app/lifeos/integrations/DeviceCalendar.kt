package app.lifeos.integrations

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An event from a calendar account on the phone (Google Calendar, Outlook, ...). Read-only. */
data class ExternalEvent(
    val id: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val calendar: String,
    val color: Int,
    val location: String,
)

/**
 * Reads the phone's calendars through CalendarContract. Google Calendar accounts signed in on the phone
 * appear here, so this shows Google events without OAuth keys. Nothing is sent anywhere.
 */
object DeviceCalendar {
    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun events(context: Context, from: Long, to: Long): List<ExternalEvent> = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, from)
            android.content.ContentUris.appendId(it, to)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.DISPLAY_COLOR, CalendarContract.Instances.EVENT_LOCATION,
        )
        val out = ArrayList<ExternalEvent>()
        runCatching {
            context.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    out += ExternalEvent(
                        id = c.getLong(0), title = c.getString(1) ?: "(ללא כותרת)", begin = c.getLong(2), end = c.getLong(3),
                        allDay = c.getInt(4) == 1, calendar = c.getString(5) ?: "", color = c.getInt(6), location = c.getString(7) ?: "",
                    )
                }
            }
        }
        out
    }
}
