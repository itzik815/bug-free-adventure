package app.myvibe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import app.myvibe.domain.Photo
import app.myvibe.domain.Vibe
import app.myvibe.domain.VibeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.ZoneId
import kotlin.math.max

/** The one place that knows the current vibe. Shared by the widget, the background worker and the app. */
class VibeRepository private constructor(private val context: Context) {
    val store = VibeStore(context)
    val location = LocationSource(context)
    private val api = WeatherApi()
    private val lock = Mutex()
    private val photos = LruCache<String, Bitmap>(3)

    fun now() = System.currentTimeMillis() / 1000

    fun vibe(state: State = store.state.value, at: Long = now()): Vibe =
        VibeEngine.vibe(at, ZoneId.systemDefault(), state.place, state.forecast, state.choices)

    /**
     * Updates location and weather when the saved forecast is older than [maxAge] seconds or the place moved.
     * Returns false when the weather could not be fetched; the saved forecast stays in use.
     */
    suspend fun refresh(maxAge: Long): Boolean = lock.withLock {
        val before = store.state.value
        if (!before.manualPlace) location.current()?.let { found ->
            // A failed name lookup must not wipe a good name for the same spot.
            val old = store.state.value.place
            val same = old != null && old.lat == found.lat && old.lon == found.lon
            store.update { if (it.manualPlace) it else it.copy(place = if (same && found.name.isBlank()) old else found) }
        }
        val place = store.state.value.place ?: return true
        val moved = before.place?.let { it.lat != place.lat || it.lon != place.lon } ?: true
        val forecast = store.state.value.forecast
        if (!moved && forecast != null && now() - forecast.fetchedAt in 0 until maxAge) return true
        withContext(Dispatchers.IO) {
            try {
                val fresh = api.forecast(place, now())
                // The user may have picked another city while this was loading.
                store.update { if (it.place?.lat == place.lat && it.place.lon == place.lon) it.copy(forecast = fresh) else it }
                true
            } catch (_: IOException) {
                // Another city's weather is worse than none.
                if (moved && before.place != null) store.update { it.copy(forecast = null) }
                false
            }
        }
    }

    suspend fun searchCity(name: String) = withContext(Dispatchers.IO) { api.searchCity(name) }

    fun photo(photo: Photo, state: State = store.state.value): Bitmap? {
        val custom = state.customPhoto
        val key = if (custom != 0L) "custom$custom" else photo.asset
        photos.get(key)?.let { return it }
        val bitmap = runCatching {
            if (custom != 0L) BitmapFactory.decodeFile(store.customPhotoFile.path)
            else context.assets.open(photo.asset).use(BitmapFactory::decodeStream)
        }.getOrNull() ?: return null
        photos.put(key, bitmap)
        return bitmap
    }

    /** Copies the chosen picture into the app, small enough for a widget. */
    suspend fun setCustomPhoto(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val k = 1440f / max(info.size.width, info.size.height)
                if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            }
            val temp = File(context.filesDir, "background.tmp")
            temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
            check(temp.renameTo(store.customPhotoFile))
            store.update { it.copy(customPhoto = System.currentTimeMillis()) }
        }.isSuccess
    }

    fun clearCustomPhoto() {
        store.update { it.copy(customPhoto = 0) }
        store.customPhotoFile.delete()
    }

    companion object {
        @Volatile private var instance: VibeRepository? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: VibeRepository(context.applicationContext).also { instance = it }
        }
    }
}
