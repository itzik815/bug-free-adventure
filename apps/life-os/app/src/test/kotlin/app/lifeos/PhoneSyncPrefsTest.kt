package app.lifeos

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.lifeos.integrations.PhoneCalendarSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Crash report from 1.5.2: "Boolean cannot be cast to Long" when the calendar loaded with phone sync on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneSyncPrefsTest {
    @Test fun syncOnWithWrittenEventsDoesNotCrash() {
        val c = ApplicationProvider.getApplicationContext<Context>()
        c.getSharedPreferences("phone_calendar_sync", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", true).putLong("calendar", 5).putString("calendar_name", "אישי (me)")
            .putLong("e12", 345).putLong("e13", 346).commit()
        assertEquals(setOf(345L, 346L), PhoneCalendarSync.exportedIds(c))
        assertTrue(PhoneCalendarSync.enabled(c))
    }

    @Test fun onlyEventKeysAreRead() {
        val m = mapOf("enabled" to true, "e7" to 70L, "e" to 1L, "e8x" to 2L, "e9" to "x", "calendar" to 5L)
        assertEquals(mapOf("e7" to 70L), PhoneCalendarSync.written(m))
    }
}
