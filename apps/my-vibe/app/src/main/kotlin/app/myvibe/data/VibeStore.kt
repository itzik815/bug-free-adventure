package app.myvibe.data

import android.content.Context
import androidx.core.content.edit
import app.myvibe.domain.Choices
import app.myvibe.domain.Condition
import app.myvibe.domain.Forecast
import app.myvibe.domain.Place
import app.myvibe.domain.Point
import app.myvibe.domain.Style
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class MusicApp(val title: String) { SPOTIFY("Spotify"), YOUTUBE_MUSIC("YouTube Music"), YOUTUBE("YouTube") }

data class State(
    val choices: Choices = Choices(),
    val music: MusicApp = MusicApp.SPOTIFY,
    val place: Place? = null,
    /** The place was picked by hand, so the phone's location is not used. */
    val manualPlace: Boolean = false,
    val forecast: Forecast? = null,
    /** Changes whenever the user's own background is replaced; 0 means the built-in photos. */
    val customPhoto: Long = 0,
)

/** All saved state in one small preferences file. One process, so the in-memory copy is always current. */
class VibeStore(context: Context) {
    private val prefs = context.getSharedPreferences("vibe", Context.MODE_PRIVATE)
    val customPhotoFile = File(context.filesDir, "background.jpg")

    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()

    @Synchronized
    fun update(change: (State) -> State) {
        val s = change(_state.value)
        _state.value = s
        prefs.edit {
            putString("style", s.choices.style.name)
            putInt("quote", s.choices.quoteOffset)
            putInt("photo", s.choices.photoOffset)
            putInt("song", s.choices.songOffset)
            putString("music", s.music.name)
            putString("place", s.place?.let { JSONObject().put("lat", it.lat).put("lon", it.lon).put("name", it.name).toString() })
            putBoolean("manual", s.manualPlace)
            putString("forecast", s.forecast?.let(::encode))
            putLong("custom", s.customPhoto)
        }
    }

    private fun read() = State(
        choices = Choices(
            enumOr(prefs.getString("style", null), Style.VIBE),
            prefs.getInt("quote", 0), prefs.getInt("photo", 0), prefs.getInt("song", 0),
        ),
        music = enumOr(prefs.getString("music", null), MusicApp.SPOTIFY),
        place = prefs.getString("place", null)?.let { runCatching { JSONObject(it).run { Place(getDouble("lat"), getDouble("lon"), getString("name")) } }.getOrNull() },
        manualPlace = prefs.getBoolean("manual", false),
        forecast = prefs.getString("forecast", null)?.let { runCatching { decode(it) }.getOrNull() },
        customPhoto = prefs.getLong("custom", 0).takeIf { customPhotoFile.exists() } ?: 0,
    )

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T) = enumValues<T>().firstOrNull { it.name == name } ?: default

    private fun encode(f: Forecast) = JSONObject().put("at", f.fetchedAt).put("points", JSONArray().apply {
        f.points.forEach { put(JSONArray().put(it.time).put(it.temp).put(it.condition.name)) }
    }).toString()

    private fun decode(s: String) = JSONObject(s).run {
        val a = getJSONArray("points")
        Forecast(getLong("at"), (0 until a.length()).map { i -> a.getJSONArray(i).run { Point(getLong(0), getDouble(1), Condition.valueOf(getString(2))) } })
    }
}
