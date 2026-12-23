package app.myvibe

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import app.myvibe.domain.*
import app.myvibe.render.VibeRenderer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/** Drawing runs every 20 minutes for the life of the widget, so it has to stay cheap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpeedTest {
    @Test fun drawingIsCheap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val renderer = VibeRenderer(context)
        val now = 1798000000L
        for (style in Style.entries) for (c in listOf(Condition.CLEAR, Condition.STORM)) {
            val v = VibeEngine.vibe(now, ZoneId.of("Asia/Jerusalem"), null, Forecast(now, listOf(Point(now, 9.0, c))), Choices())
            val photo = context.assets.open(v.photo.asset).use(BitmapFactory::decodeStream)
            val times = (1..7).map { val t = System.nanoTime(); renderer.render(340f, 176f, 3f, v, style, photo).recycle(); (System.nanoTime() - t) / 1_000_000 }.sorted()
            println("SPEED $style $c median=${times[3]}ms")
            assertTrue("$style $c took ${times[3]} ms", times[3] < 400)
        }
    }
}
