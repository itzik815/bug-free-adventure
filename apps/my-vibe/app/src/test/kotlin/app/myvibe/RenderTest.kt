package app.myvibe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import app.myvibe.domain.*
import app.myvibe.render.VibeRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** Draws the real widget with Android's own graphics code and leaves the pictures in build/shots to look at. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val renderer = VibeRenderer(context)
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val hours = mapOf(DayPart.MORNING to "07:40", DayPart.DAY to "12:50", DayPart.EVENING to "16:05", DayPart.NIGHT to "21:00")

    private fun vibe(part: DayPart, c: Condition, temp: Double, offset: Int = 0): Vibe {
        val now = LocalDateTime.parse("2026-12-23T${hours[part]}").atZone(zone).toEpochSecond()
        return VibeEngine.vibe(now, zone, Place(31.78, 35.22, "ירושלים"), Forecast(now, listOf(Point(now, temp, c))), Choices(quoteOffset = offset, photoOffset = offset, songOffset = offset))
            .also { assertEquals(part, it.part) }
    }

    private fun photo(v: Vibe) = context.assets.open(v.photo.asset).use(BitmapFactory::decodeStream)
    private fun save(b: Bitmap, name: String) = File(System.getProperty("shots")!!).apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun sheet(name: String, cols: Int, w: Float, h: Float, d: Float, tiles: List<Bitmap>) {
        val (tw, th) = (w * d).toInt() to (h * d).toInt()
        val out = Bitmap.createBitmap(cols * tw, (tiles.size + cols - 1) / cols * th, Bitmap.Config.ARGB_8888)
        val c = Canvas(out).apply { drawColor(0xFFE1E2E6.toInt()) }
        tiles.forEachIndexed { i, b -> c.drawBitmap(b, (i % cols * tw).toFloat(), (i / cols * th).toFloat(), null) }
        save(out, name)
    }

    @Test fun allStylesAndHours() = sheet("styles", 4, 340f, 176f, 1.5f, Style.entries.flatMap { s ->
        DayPart.entries.map { p -> vibe(p, Condition.CLEAR, listOf(11.0, 23.0, 14.0, 8.0)[p.ordinal]).let { renderer.render(340f, 176f, 1.5f, it, s, photo(it)) } }
    })

    @Test fun allWeather() = sheet("weather", 4, 340f, 176f, 1.5f, Condition.entries.drop(1).flatMap { c ->
        DayPart.entries.map { p -> vibe(p, c, -3.0 + c.ordinal * 4, 1).let { renderer.render(340f, 176f, 1.5f, it, Style.VIBE, photo(it)) } }
    })

    @Test fun allSizes() {
        val out = Bitmap.createBitmap(2000, 1500, Bitmap.Config.ARGB_8888)
        val c = Canvas(out).apply { drawColor(0xFFE1E2E6.toInt()) }
        var y = 0f
        for ((s, p) in listOf(Style.VIBE to DayPart.EVENING, Style.GLASS to DayPart.NIGHT, Style.MINIMAL to DayPart.DAY)) {
            var x = 0f
            for ((w, h) in listOf(160f to 80f, 340f to 80f, 165f to 165f, 250f to 120f, 340f to 300f)) {
                val v = vibe(p, Condition.PARTLY, 17.0, 5)
                c.drawBitmap(renderer.render(w, h, 1.55f, v, s, photo(v)), x, y, null); x += w * 1.55f + 6
            }
            y += 480
        }
        save(out, "sizes")
    }

    @Test fun hero() {
        val v = vibe(DayPart.EVENING, Condition.CLEAR, 14.0)
        save(renderer.render(340f, 176f, 3f, v, Style.VIBE, photo(v)), "hero")
    }

    @Test fun survivesAnySizeAndNoPhoto() {
        for (s in Style.entries) for (w in listOf(40f, 73f, 140f, 236f, 420f, 700f)) for (h in listOf(30f, 58f, 117f, 137f, 219f, 640f))
            renderer.render(w, h, 1f, vibe(DayPart.NIGHT, Condition.STORM, -12.0), s, null).also { assertEquals(w.toInt(), it.width) }
    }

    /** White text on every photo keeps the WCAG contrast for large text (3:1), before counting its shadow. */
    @Test fun textStaysReadable() {
        val tooBright = mutableListOf<String>()
        for (p in DayPart.entries) for (c in Condition.entries) for (i in 0 until Photos.of(p, c).size) {
            val v = vibe(p, c, 9.0, i)
            val blank = v.copy(quote = Quote(""), subtitle = "", temp = null)
            val b = renderer.render(340f, 176f, 1f, blank, Style.VIBE, photo(v))
            fun behind(xs: IntRange, ys: IntRange): Double {
                val all = xs.step(4).flatMap { x -> ys.step(4).map { y -> b.getPixel(x, y) } }
                fun lin(v: Int) = (v / 255.0).let { if (it <= .04045) it / 12.92 else Math.pow((it + .055) / 1.055, 2.4) }
                val luminance = all.sumOf { .2126 * lin(it shr 16 and 255) + .7152 * lin(it shr 8 and 255) + .0722 * lin(it and 255) } / all.size
                return 1.05 / (luminance + .05)
            }
            for ((what, l) in listOf("title" to behind(200..260, 22..44), "quote" to behind(115..225, 98..128)))
                if (l < 3.0) tooBright += "$p $c photo ${v.photo.id} $what: $l"
        }
        assertEquals(emptyList<String>(), tooBright)
    }
}
