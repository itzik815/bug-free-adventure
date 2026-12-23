package app.lifeos

import android.app.Application
import android.content.Context
import app.lifeos.data.LifeDatabase
import app.lifeos.data.SettingsRepository
import app.lifeos.notifications.Notifier
import app.lifeos.notifications.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

/** Manual dependency container: one database, one settings store. */
class AppContainer(val context: Context) {
    val db: LifeDatabase by lazy { LifeDatabase.build(context) }
    val settings = SettingsRepository(context)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Call after any change that can affect notifications. */
    fun changed() {
        ReminderScheduler.request(context)
        app.lifeos.widget.TodayWidget.refresh(context)
        if (app.lifeos.integrations.PhoneCalendarSync.enabled(context)) scope.launch {
            runCatching { app.lifeos.integrations.PhoneCalendarSync.sync(context, db) }
        }
    }
}

class LifeApp : Application(), androidx.work.Configuration.Provider {
    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().build()

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        container = AppContainer(this)
        Notifier.createChannels(this)
        ReminderScheduler.ensurePeriodic(this)
        ReminderScheduler.request(this)
        registerActivityLifecycleCallbacks(app.lifeos.overlay.Overlay.ForegroundTracker)
        app.lifeos.overlay.Overlay.syncAsync(this)
    }
}

val Context.lifeApp: LifeApp get() = applicationContext as LifeApp
