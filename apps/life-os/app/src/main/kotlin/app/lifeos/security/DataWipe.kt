package app.lifeos.security

import android.content.Context
import app.lifeos.lifeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** "Delete all my data": database, documents, settings and scheduled alarms. */
object DataWipe {
    suspend fun wipe(context: Context) = withContext(Dispatchers.IO) {
        val c = context.lifeApp.container
        c.db.clearAllTables()
        File(context.filesDir, "documents").deleteRecursively()
        File(context.cacheDir, "exports").deleteRecursively()
        File(context.filesDir, "last-crash.txt").delete()
        File(context.filesDir, "ocr-running").delete()
        c.settings.clear()
        // Re-plan with the empty database: cancels every alarm that was scheduled from the deleted data.
        app.lifeos.notifications.ReminderScheduler.reschedule(context)
    }
}
