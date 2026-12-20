package app.lifeos

import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.lifeos.data.Priority
import app.lifeos.data.TaskEntity
import app.lifeos.overlay.QuickAssistantActivity
import app.lifeos.widget.TodayWidget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The home-screen widget renders real data and its buttons open the assistant. */
@RunWith(RobolectricTestRunner::class)
// SDK 33: Robolectric's RemoteViews view-recycling on 34+ fails on re-apply (test-only issue).
@Config(sdk = [33])
class WidgetTest {
    @Test fun rendersTodayAndOpensVoice() {
        val app = ApplicationProvider.getApplicationContext<LifeApp>()
        val c = app.container
        val today = LocalDate.now().toEpochDay()
        runBlocking {
            c.settings.update { it.copy(onboarded = true) }
            c.db.tasks().insert(TaskEntity(title = "לקנות חלב", dueDate = today))
            c.db.tasks().insert(TaskEntity(title = "לשלם חשמל", dueDate = today - 2, priority = Priority.HIGH))
            c.db.tasks().insert(TaskEntity(title = "משימה בלי תאריך"))
        }
        val awm = shadowOf(android.appwidget.AppWidgetManager.getInstance(app))
        val id = awm.createWidget(TodayWidget::class.java, R.layout.widget_today)
        runBlocking { TodayWidget.render(app, intArrayOf(id)) }
        val v = awm.getViewFor(id)

        val hebrew = v.findViewById<TextView>(R.id.w_hebrew).text.toString()
        assertTrue("hebrew date: $hebrew", hebrew.contains("תש"))
        val items = v.findViewById<TextView>(R.id.w_items).text.toString()
        assertTrue(items, items.contains("לקנות חלב"))
        assertTrue(items, items.contains("לשלם חשמל (באיחור)"))
        assertTrue("late first: $items", items.indexOf("לשלם חשמל") < items.indexOf("לקנות חלב"))
        assertTrue(!items.contains("בלי תאריך"))

        v.findViewById<android.view.View>(R.id.w_mic).performClick()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(QuickAssistantActivity::class.java.name, started.component?.className)
        assertEquals(true, started.getBooleanExtra(QuickAssistantActivity.EXTRA_VOICE, false))
    }
}
