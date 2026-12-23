package app.myvibe

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import app.myvibe.data.MusicApp
import app.myvibe.data.State
import app.myvibe.data.VibeRepository
import app.myvibe.data.VibeStore
import app.myvibe.domain.*
import app.myvibe.ui.MainActivity
import app.myvibe.widget.VibeWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val repo = VibeRepository.get(app)

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        val now = repo.now()
        repo.store.update { State(place = Place(31.78, 35.22, "ירושלים"), forecast = Forecast(now, listOf(Point(now - 60, 21.0, Condition.CLEAR), Point(now + 90_000, 21.0, Condition.CLEAR)))) }
    }

    private fun show(w: Int, h: Int): View {
        val awm = AppWidgetManager.getInstance(app)
        val id = shadowOf(awm).createWidget(VibeWidget::class.java, R.layout.widget_vibe)
        awm.updateAppWidgetOptions(id, Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h) })
        VibeWidget.draw(app, intArrayOf(id))
        return shadowOf(awm).getViewFor(id)
    }

    @Test fun showsTheMomentAndOpensAppAndSong() {
        val v = show(340, 170)
        val image = v.findViewById<ImageView>(R.id.widget_image)
        val bitmap = (image.drawable as BitmapDrawable).bitmap
        assertEquals(2f, bitmap.width / bitmap.height.toFloat(), .02f)
        assertTrue(image.contentDescription.toString(), image.contentDescription.contains("21 מעלות"))
        image.performClick()
        assertEquals(MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
        val song = v.findViewById<View>(R.id.widget_song)
        assertEquals(View.VISIBLE, song.visibility)
        song.performClick()
        assertEquals("https://open.spotify.com/track/${repo.vibe().song.spotifyId}", shadowOf(app).nextStartedActivity.dataString)
    }

    @Test fun songOpensInTheChosenApp() {
        repo.store.update { it.copy(music = MusicApp.YOUTUBE_MUSIC) }
        show(340, 170).findViewById<View>(R.id.widget_song).performClick()
        assertTrue(shadowOf(app).nextStartedActivity.dataString!!.startsWith("https://music.youtube.com/search?q="))
    }

    /** The glass button of a tall widget is drawn 13 to 44 dp above the card's edge; the tappable area has to cover it. */
    @Test fun songButtonOfATallWidgetIsFullyTappable() {
        val v = show(262, 207 + 30)
        assertEquals(View.GONE, v.findViewById<View>(R.id.widget_song).visibility)
        val song = v.findViewById<View>(R.id.widget_song_tall)
        assertEquals(View.VISIBLE, song.visibility)
        assertTrue(song.layoutParams.height >= 63 * app.resources.displayMetrics.density)
        song.performClick()
        assertTrue(shadowOf(app).nextStartedActivity.dataString!!.startsWith("https://open.spotify.com/track/"))
    }

    @Test fun smallWidgetHasNoHiddenSongButton() =
        assertEquals(View.GONE, show(160, 80).findViewById<View>(R.id.widget_song).visibility)

    @Test fun nextDrawIsScheduledWithoutWakingThePhone() {
        show(340, 170)
        val alarm = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).nextScheduledAlarm
        assertNotNull(alarm)
        assertEquals(AlarmManager.RTC, alarm!!.type)
        assertTrue(alarm.triggerAtTime / 1000 - repo.now() in 30..1260)
    }

    @Test fun stateSurvivesARestart() {
        val store = VibeStore(app)
        store.update { repo.store.state.value.copy(choices = Choices(Style.GLASS, 3, 2, 1), music = MusicApp.YOUTUBE) }
        assertEquals(store.state.value, VibeStore(app).state.value)
    }
}
