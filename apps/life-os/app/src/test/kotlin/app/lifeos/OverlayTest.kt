package app.lifeos

import android.content.Intent
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import app.lifeos.overlay.BubbleService
import app.lifeos.overlay.QuickAssistantActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/** The bubble that floats over other apps, and the quick window it opens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class OverlayTest {
    private val app get() = ApplicationProvider.getApplicationContext<LifeApp>()
    private fun views(wm: WindowManager): List<android.view.View> = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowWindowManagerImpl>(wm).views

    @Test fun serviceDrawsBubbleOverOtherApps() {
        ShadowSettings.setCanDrawOverlays(true)
        runBlocking { app.container.settings.update { it.copy(floatingBubble = true, onboarded = true) } }
        val controller = Robolectric.buildService(BubbleService::class.java).create()
        val wm = app.getSystemService(WindowManager::class.java)
        val views = views(wm)
        assertEquals(1, views.size)
        val lp = views.single().layoutParams as WindowManager.LayoutParams
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, lp.type)
        assertTrue(lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        // Tap opens the quick assistant window.
        val v = views.single()
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 50, android.view.MotionEvent.ACTION_UP, 10f, 10f, 0))
        val started = shadowOf(app).nextStartedActivity
        assertEquals(QuickAssistantActivity::class.java.name, started.component?.className)
        assertEquals(false, started.getBooleanExtra(QuickAssistantActivity.EXTRA_VOICE, true))
        controller.destroy()
        assertEquals(0, views(wm).size)
    }

    @Test fun noPermissionNoBubble() {
        ShadowSettings.setCanDrawOverlays(false)
        Robolectric.buildService(BubbleService::class.java).create()
        assertEquals(0, views(app.getSystemService(WindowManager::class.java)).size)
    }

    @Test fun quickWindowStartsHebrewVoice() {
        runBlocking { app.container.settings.update { it.copy(onboarded = true) } }
        val ri = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply { packageName = "com.google.android.googlequicksearchbox"; name = "Recognizer" }
        }
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), ri)
        val intent = Intent(app, QuickAssistantActivity::class.java).putExtra(QuickAssistantActivity.EXTRA_VOICE, true)
        val activity = Robolectric.buildActivity(QuickAssistantActivity::class.java, intent).setup().get()
        repeat(20) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(100) }
        val started = shadowOf(activity).nextStartedActivityForResult
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, started?.intent?.action)
        assertEquals("he-IL", started.intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
    }
}
