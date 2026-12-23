package app.myvibe.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Moves the sun along. A non-waking, inexact alarm: a sleeping phone sleeps on and catches up when it wakes. */
object Ticker {
    const val ACTION = "app.myvibe.TICK"
    private const val STEP = 20 * 60L

    private fun intent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, VibeWidget::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(context: Context, now: Long, nextChange: Long) {
        val at = minOf(now + STEP, maxOf(nextChange + 5, now + 60))
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, at * 1000, intent(context))
    }

    fun stop(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(intent(context))
}
