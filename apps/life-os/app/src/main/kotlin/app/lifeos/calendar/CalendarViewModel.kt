package app.lifeos.calendar

import app.lifeos.integrations.PhoneCalendarSync
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lifeos.data.AppSettings
import app.lifeos.data.CalendarMode
import app.lifeos.data.EventEntity
import app.lifeos.data.TaskEntity
import app.lifeos.integrations.DeviceCalendar
import app.lifeos.integrations.ExternalEvent
import app.lifeos.lifeApp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.lifeApp.container
    private val zone: ZoneId get() = ZoneId.systemDefault()

    val settings: StateFlow<AppSettings?> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val range = MutableStateFlow(LocalDate.now().minusDays(42) to LocalDate.now().plusDays(42))

    val events: StateFlow<List<EventEntity>> = range.flatMapLatest { (f, t) ->
        c.db.events().inRange(f.atStartOfDay(zone).toInstant().toEpochMilli(), t.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val tasks: StateFlow<List<TaskEntity>> = c.db.tasks().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val personal = c.db.personalDates().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val external = MutableStateFlow<List<ExternalEvent>>(emptyList())

    init {
        viewModelScope.launch {
            combine(range, settings) { r, s -> r to (s?.deviceCalendar == true) }.collect { (r, on) ->
                external.value = if (on) DeviceCalendar.events(
                    getApplication(), r.first.atStartOfDay(zone).toInstant().toEpochMilli(),
                    r.second.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                ).let { all -> val mine = PhoneCalendarSync.exportedIds(getApplication()); all.filter { it.id !in mine } }
                else emptyList()
            }
        }
    }

    fun setRange(from: LocalDate, to: LocalDate) {
        if (range.value != from to to) range.value = from to to
    }

    fun setMode(mode: CalendarMode) = viewModelScope.launch { c.settings.update { it.copy(calendarMode = mode) } }

    fun save(e: EventEntity) = viewModelScope.launch {
        if (e.id == 0L) c.db.events().insert(e) else c.db.events().update(e)
        c.changed()
    }

    fun delete(e: EventEntity) = viewModelScope.launch { c.db.events().delete(e); c.changed() }

    /** Drag & drop: move an event by [minutes], keeping its length. */
    fun move(e: EventEntity, minutes: Long) = viewModelScope.launch {
        if (minutes == 0L) return@launch
        val d = minutes * 60_000
        c.db.events().update(e.copy(startMillis = e.startMillis + d, endMillis = e.endMillis + d))
        c.changed()
    }

    fun toggleTask(t: TaskEntity) = viewModelScope.launch {
        c.db.tasks().update(t.copy(done = !t.done, doneAt = if (!t.done) System.currentTimeMillis() else null))
        c.changed()
    }
}
