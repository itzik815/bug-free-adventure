package app.lifeos.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.lifeos.MainActivity
import app.lifeos.R
import app.lifeos.data.SnapshotSource
import app.lifeos.lifeApp
import app.lifeos.overlay.QuickAssistantActivity
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Home-screen widget: Hebrew date, Shabbat / chag times, today's items, and buttons to the assistant. */
class TodayWidget : AppWidgetProvider() {
    companion object {
        const val ACTION_REFRESH = "app.lifeos.widget.REFRESH"

        /** Re-renders every placed widget. Safe to call often; does nothing when none is placed. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = ids(app)
            if (ids.isEmpty()) return
            val c = app.lifeApp.container
            c.scope.launch { render(app, ids) }
        }

        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TodayWidget::class.java))

        suspend fun render(context: Context, ids: IntArray) {
            val c = context.lifeApp.container
            val s = c.settings.current()
            val views = RemoteViews(context.packageName, R.layout.widget_today)
            val data = runCatching { WidgetContent.build(s, SnapshotSource.now(c)) }.getOrNull()
            if (data != null) {
                views.setTextViewText(R.id.w_hebrew, data.hebrewDate)
                views.setTextViewText(R.id.w_gregorian, data.gregorian)
                views.setTextViewText(R.id.w_jewish, data.jewishLine)
                views.setViewVisibility(R.id.w_jewish, if (data.jewishLine.isBlank()) View.GONE else View.VISIBLE)
                if (data.timeLabel != null) {
                    views.setTextViewText(R.id.w_time, "${data.timeLabel}: ${data.timeValue} · ${s.place.name}")
                    views.setViewVisibility(R.id.w_time, View.VISIBLE)
                } else views.setViewVisibility(R.id.w_time, View.GONE)
                val lines = data.items.ifEmpty { listOf("אין אירועים או משימות להיום.") } +
                    (if (data.more > 0) listOf("ועוד ${data.more}…") else emptyList())
                views.setTextViewText(R.id.w_items, lines.joinToString("\n"))
            } else {
                views.setTextViewText(R.id.w_hebrew, "LIFE OS")
                views.setTextViewText(R.id.w_items, "פתחו את האפליקציה פעם אחת כדי להתחיל.")
            }
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 10,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            views.setOnClickPendingIntent(R.id.w_mic, quick(context, 11, voice = true))
            views.setOnClickPendingIntent(R.id.w_assistant, quick(context, 12, voice = false))
            AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
            scheduleMidnight(context)
        }

        private fun quick(context: Context, code: Int, voice: Boolean) = PendingIntent.getActivity(context, code,
            Intent(context, QuickAssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(QuickAssistantActivity.EXTRA_VOICE, voice),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** New day → new dates and items. Inexact, no wake-up: it runs when the phone is next awake. */
        private fun scheduleMidnight(context: Context) {
            val zone = ZoneId.systemDefault()
            val at = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + 60_000
            val pi = PendingIntent.getBroadcast(context, 13, Intent(context, TodayWidget::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, at, pi)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) = renderAsync(context, appWidgetIds)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> renderAsync(context, ids(context))
        }
    }

    private fun renderAsync(context: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val pending = goAsync()
        val app = context.applicationContext
        app.lifeApp.container.scope.launch {
            try { render(app, ids) } finally { pending.finish() }
        }
    }
}
