package app.myvibe.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.os.BundleCompat
import app.myvibe.R
import app.myvibe.data.VibeRepository
import app.myvibe.data.open
import app.myvibe.render.Room
import app.myvibe.render.VibeRenderer
import app.myvibe.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.sqrt

class VibeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        RefreshWorker.schedule(context)
        async { draw(context, ids) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        async { draw(context, intArrayOf(id)) }

    override fun onEnabled(context: Context) = RefreshWorker.now(context)

    override fun onDisabled(context: Context) {
        Ticker.stop(context)
        RefreshWorker.stop(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Ticker.ACTION, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                async { drawAll(context) }
            else -> super.onReceive(context, intent)
        }
    }

    private fun async(block: () -> Unit) {
        val pending = goAsync()
        scope.launch {
            try { block() } finally { pending?.finish() }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, VibeWidget::class.java))

        fun drawAll(context: Context) = draw(context, ids(context))

        @Synchronized
        fun draw(context: Context, ids: IntArray) {
            if (ids.isEmpty()) return
            val repo = VibeRepository.get(context)
            val state = repo.store.state.value
            val vibe = repo.vibe(state)
            val photo = repo.photo(vibe.photo, state)
            val renderer = VibeRenderer(context)
            val manager = AppWidgetManager.getInstance(context)
            val screen = context.resources.displayMetrics
            for (id in ids) {
                val sizes = sizes(manager.getAppWidgetOptions(id))
                // The system refuses a widget whose pictures outweigh 1.5 screens; stay well under that in total.
                val budget = screen.widthPixels.toLong() * screen.heightPixels / sizes.size
                val views = sizes.associateWith { size ->
                    val full = size.width * size.height * screen.density * screen.density
                    val density = if (full > budget) screen.density * sqrt(budget / full) else screen.density
                    val image = renderer.render(size.width, size.height, density, vibe, state.choices.style, photo)
                    RemoteViews(context.packageName, R.layout.widget_vibe).apply {
                        setImageViewBitmap(R.id.widget_image, image)
                        setContentDescription(R.id.widget_image, vibe.spoken)
                        setOnClickPendingIntent(R.id.widget_image, activity(context, 1, Intent(context, MainActivity::class.java)))
                        val area = when {
                            !Room.showsSong(size.width, size.height) -> null
                            Room.of(size.width, size.height) == Room.STACKED -> R.id.widget_song_tall
                            else -> R.id.widget_song
                        }
                        for (id in listOf(R.id.widget_song, R.id.widget_song_tall)) setViewVisibility(id, if (id == area) View.VISIBLE else View.GONE)
                        if (area != null) {
                            setContentDescription(area, context.getString(R.string.open_song, vibe.song.title, vibe.song.artist))
                            setOnClickPendingIntent(area, activity(context, 2, state.music.open(vibe.song)))
                        }
                    }
                }
                val content = if (Build.VERSION.SDK_INT >= 31 && views.size > 1) RemoteViews(views) else views.values.first()
                manager.updateAppWidget(id, content)
            }
            Ticker.schedule(context, repo.now(), vibe.nextChange)
        }

        private fun activity(context: Context, code: Int, intent: Intent) =
            PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** The sizes the launcher may show this widget at (upright and sideways), in dp. */
        internal fun sizes(options: Bundle): List<SizeF> {
            if (Build.VERSION.SDK_INT >= 31) {
                val exact = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                    ?.filter { it.width >= 40 && it.height >= 30 }?.distinct()
                if (!exact.isNullOrEmpty()) return exact.take(4)
            }
            val w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            return listOf(if (w >= 40 && h >= 30) SizeF(w.toFloat(), h.toFloat()) else SizeF(340f, 170f))
        }
    }
}
