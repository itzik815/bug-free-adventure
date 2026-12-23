package app.myvibe.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.myvibe.data.MusicApp
import app.myvibe.data.State
import app.myvibe.data.VibeRepository
import app.myvibe.domain.Choices
import app.myvibe.domain.Place
import app.myvibe.domain.Style
import app.myvibe.domain.Vibe
import app.myvibe.render.VibeRenderer
import app.myvibe.widget.VibeWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Screen(val state: State, val vibe: Vibe)

class VibeViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = VibeRepository.get(app)
    private val renderer = VibeRenderer(app)
    private val clock = MutableStateFlow(repo.now())

    val screen = combine(repo.store.state, clock) { s, now -> Screen(s, repo.vibe(s, now)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Screen(repo.store.state.value, repo.vibe()))

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    val hasLocation get() = repo.location.granted()
    val hasBackgroundLocation get() = repo.location.grantedInBackground()

    fun tick() { clock.value = repo.now() }

    fun refresh(maxAge: Long = 20 * 60) = viewModelScope.launch {
        _busy.value = true
        try {
            val ok = repo.refresh(maxAge)
            val s = repo.store.state.value
            _message.value = when {
                !ok && s.forecast == null -> "אין חיבור כרגע. מזג האוויר יופיע כשהרשת תחזור"
                !ok -> "אין חיבור. מוצגת התחזית השמורה"
                s.place == null && hasLocation && !repo.location.enabled() -> "המיקום כבוי בטלפון. אפשר להדליק אותו או לבחור עיר"
                s.place == null && hasLocation -> "לא הצלחנו למצוא את המיקום. אפשר לבחור עיר בהגדרות"
                else -> null
            }
        } finally {
            _busy.value = false
            tick()
        }
        redraw()
    }

    private suspend fun redraw() = withContext(Dispatchers.Default) { VibeWidget.drawAll(getApplication()) }

    private fun change(f: (State) -> State) {
        repo.store.update(f)
        viewModelScope.launch { redraw() }
    }

    private fun choose(f: (Choices) -> Choices) = change { it.copy(choices = f(it.choices)) }
    fun nextQuote() = choose { it.copy(quoteOffset = it.quoteOffset + 1) }
    fun nextSong() = choose { it.copy(songOffset = it.songOffset + 1) }
    fun style(s: Style) = choose { it.copy(style = s) }
    fun music(m: MusicApp) = change { it.copy(music = m) }

    /** Another built-in photo. From the user's own picture this goes back to the changing ones. */
    fun nextPhoto() {
        if (screen.value.state.customPhoto != 0L) removePhoto()
        else choose { it.copy(photoOffset = it.photoOffset + 1) }
    }

    fun ownPhoto(uri: Uri) = viewModelScope.launch {
        if (repo.setCustomPhoto(uri)) redraw() else _message.value = "לא הצלחנו לפתוח את התמונה. אפשר לנסות תמונה אחרת"
    }

    fun removePhoto() {
        repo.clearCustomPhoto()
        viewModelScope.launch { redraw() }
    }

    fun city(place: Place) {
        repo.store.update { it.copy(place = place, manualPlace = true, forecast = null) }
        refresh(0)
    }

    fun phoneLocation() {
        repo.store.update { it.copy(manualPlace = false) }
        refresh()
    }

    /** Null means the search itself failed. */
    suspend fun search(name: String) = try {
        repo.searchCity(name)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun draw(screen: Screen, w: Float, h: Float, density: Float, style: Style): Bitmap = withContext(Dispatchers.Default) {
        renderer.render(w, h, density, screen.vibe, style, repo.photo(screen.vibe.photo, screen.state))
    }

    /** A few pixels of the photo; stretched over the screen they become a soft wash of its colours. */
    suspend fun backdrop(screen: Screen): Bitmap? = withContext(Dispatchers.Default) {
        repo.photo(screen.vibe.photo, screen.state)?.let { Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(it, 60, 40, true), 9, 12, true) }
    }
}
