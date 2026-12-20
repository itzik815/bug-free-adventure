package app.lifeos.overlay

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.lifeos.lifeApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Starts / stops the assistant bubble that floats over other apps. */
object Overlay {
    /** True while one of our own screens is in front: the in-app bubble is used instead. */
    val appInFront = MutableStateFlow(false)

    fun canDraw(context: Context) = Settings.canDrawOverlays(context)

    /** Opens the system screen "display over other apps" for this app. */
    fun permissionIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Runs the service only when the user turned the bubble on and granted the permission. */
    fun sync(context: Context, enabled: Boolean) {
        val i = Intent(context, BubbleService::class.java)
        if (enabled && canDraw(context)) {
            runCatching { ContextCompat.startForegroundService(context, i) }
        } else {
            context.stopService(i)
        }
    }

    /** Saves the choice, then starts / stops the service once the setting is stored. */
    fun setEnabled(context: Context, on: Boolean) {
        val app = context.applicationContext
        val c = app.lifeApp.container
        c.scope.launch {
            c.settings.update { it.copy(floatingBubble = on) }
            ContextCompat.getMainExecutor(app).execute { sync(app, on) }
        }
    }

    fun syncAsync(context: Context) {
        val c = context.lifeApp.container
        c.scope.launch {
            val on = c.settings.current().floatingBubble
            ContextCompat.getMainExecutor(context).execute { sync(context.applicationContext, on) }
        }
    }

    object ForegroundTracker : Application.ActivityLifecycleCallbacks {
        private var resumed = 0
        override fun onActivityResumed(a: Activity) { resumed++; appInFront.value = true }
        override fun onActivityPaused(a: Activity) { resumed = (resumed - 1).coerceAtLeast(0); appInFront.value = resumed > 0 }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }
}
