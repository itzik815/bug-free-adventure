package app.myvibe.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import app.myvibe.R
import app.myvibe.domain.Condition
import app.myvibe.domain.DayPart
import app.myvibe.domain.Quote
import app.myvibe.domain.Style
import app.myvibe.domain.Vibe
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** How much fits in a widget of a given size. */
enum class Room { STRIP, DOME, STACKED;
    companion object {
        fun of(w: Float, h: Float) = when {
            h >= 220 || (w < 235 && h >= 135) -> STACKED
            h >= 118 -> DOME
            else -> STRIP
        }

        /** Whether the recommended song is shown, and so can be tapped. */
        fun showsSong(w: Float, h: Float) = when (of(w, h)) {
            STRIP -> false
            DOME -> h >= 138
            STACKED -> h >= 200 && w >= 150
        }
    }
}

/**
 * Draws one [Vibe] at the exact size of a widget. All measures are in dp; the canvas is scaled once.
 * Hebrew first: the title sits on the right and the temperature on the left.
 */
class VibeRenderer(context: Context) {
    private val light = ResourcesCompat.getFont(context, R.font.heebo_light)
    private val regular = ResourcesCompat.getFont(context, R.font.heebo_regular)
    private val medium = ResourcesCompat.getFont(context, R.font.heebo_medium)

    fun render(w: Float, h: Float, density: Float, vibe: Vibe, style: Style, photo: Bitmap?): Bitmap {
        val bitmap = createBitmap((w * density).toInt().coerceAtLeast(1), (h * density).toInt().coerceAtLeast(1))
        val canvas = Canvas(bitmap)
        canvas.scale(density, density)
        Scene(canvas, bitmap, density, w, h, vibe, style, photo).draw()
        return bitmap
    }

    private inner class Scene(
        var c: Canvas, var out: Bitmap, val density: Float, val w: Float, val h: Float,
        val vibe: Vibe, val style: Style, val photo: Bitmap?,
    ) {
        val pal = Palette.of(vibe.part, vibe.condition)
        val framed = style == Style.VIBE || style == Style.SKY
        val pad = if (h < 95) 4f else 7f
        val outer = RectF(pad, pad * .5f, w - pad, h - pad * 1.5f)
        val radius = min(min(outer.width(), outer.height()) * .34f, 42f)
        val bezel = if (framed) (outer.height() * .05f).coerceIn(4f, 8f) else 0f
        val card = RectF(outer).apply { inset(bezel, bezel) }
        val cardRadius = radius - bezel * .8f
        val room = Room.of(w, h)
        val showSong = Room.showsSong(w, h)
        val inset = (card.height() * .16f).coerceIn(13f, 22f) + if (framed) 0f else 2f
        val titleSize = (card.height() * .135f).coerceIn(15f, 21f)
        val subSize = titleSize * .62f
        val night = vibe.part == DayPart.NIGHT

        fun draw() {
            shadowAndFrame()
            inCard {
                background()
                weather()
                scrim()
                when (style) {
                    Style.VIBE, Style.SKY -> arcLayout()
                    Style.GLASS -> glassLayout()
                    Style.MINIMAL -> minimalLayout()
                }
            }
            // A hairline of light on the edge, like the rim of a glass.
            val rim = stroke(if (framed) .7f else 1f)
            rim.shader = vertical(card.top, card.bottom, Color.WHITE.alpha(if (framed) .28f else .5f), Color.WHITE.alpha(.08f))
            c.drawRoundRect(RectF(card).apply { inset(.5f, .5f) }, cardRadius, cardRadius, rim)
        }

        // ---- Card ----

        /** Draws on a plain rectangle and rounds it once at the end; clipping every single stroke is far slower. */
        inline fun inCard(draw: () -> Unit) {
            val target = c
            val layer = createBitmap(out.width, out.height).apply { setHasAlpha(false) }
            out = layer
            c = Canvas(layer).apply { scale(this@Scene.density, this@Scene.density); clipRect(card.left - 1, card.top - 1, card.right + 1, card.bottom + 1) }
            draw()
            c = target
            val picture = Paint(Paint.ANTI_ALIAS_FLAG)
            picture.shader = BitmapShader(layer, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(1 / density, 1 / density) }) }
            c.drawRoundRect(card, cardRadius, cardRadius, picture)
        }

        fun shadowAndFrame() {
            val glow = if (night) Color.BLACK else pal.bottom
            val shadow = fill(androidx.core.graphics.ColorUtils.blendARGB(glow, Color.BLACK, .35f).alpha(.42f))
            shadow.maskFilter = blur(pad * .75f)
            c.drawRoundRect(RectF(outer).apply { inset(pad * .35f, pad * .3f); offset(0f, pad * .75f) }, radius, radius, shadow)
            if (!framed) return
            val body = fill(Color.WHITE)
            body.shader = vertical(outer.top, outer.bottom, 0xFFF6F5F3.toInt(), if (night) 0xFFD2D3D5.toInt() else 0xFFE3E0DD.toInt())
            c.drawRoundRect(outer, radius, radius, body)
            val edge = stroke(.8f)
            edge.shader = vertical(outer.top, outer.bottom, Color.WHITE, Color.WHITE.alpha(.45f))
            c.drawRoundRect(RectF(outer).apply { inset(.4f, .4f) }, radius, radius, edge)
        }

        fun background() {
            val painted = style == Style.SKY || photo == null
            val sky = fill(pal.mid).apply { isDither = painted } // Smooth steps where there is nothing but a gradient.
            sky.shader = LinearGradient(0f, card.top, 0f, card.bottom, intArrayOf(pal.top, pal.mid, pal.bottom), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(card, sky)
            if (painted || photo == null) {
                if (night && vibe.condition <= Condition.PARTLY) stars()
                clouds()
                return
            }
            val scale = max(card.width() / photo.width, card.height() / photo.height)
            val dx = card.centerX() - photo.width * scale / 2
            val spare = photo.height * scale - card.height()
            val m = Matrix().apply { setScale(scale, scale); postTranslate(dx, card.top - spare * vibe.photo.focus) }
            c.drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG))
            // Pull every photo toward the colours of the hour, so the set feels like one family.
            val k = if (framed) 1f else .55f
            val grade = fill(Color.WHITE)
            grade.shader = LinearGradient(
                0f, card.top, 0f, card.bottom,
                intArrayOf(pal.top.alpha(.26f * k), pal.mid.alpha(.06f * k), pal.bottom.alpha(.2f * k)), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP,
            )
            c.drawRect(card, grade)
        }

        fun stars() {
            val rnd = Random(7)
            repeat((card.width() * card.height() / 420).toInt().coerceIn(20, 160)) {
                val p = fill(Color.WHITE.alpha(.15f + rnd.nextFloat() * .65f))
                c.drawCircle(card.left + rnd.nextFloat() * card.width(), card.top + rnd.nextFloat() * card.height() * .8f, .3f + rnd.nextFloat() * .6f, p)
            }
        }

        fun clouds() {
            val strength = when (vibe.condition) {
                Condition.CLEAR -> if (night) 0f else .16f
                Condition.PARTLY -> .26f
                Condition.CLOUDY, Condition.RAIN, Condition.SNOW -> .34f
                Condition.FOG -> .3f
                Condition.STORM -> .2f
            } * if (night) .4f else 1f
            if (strength == 0f) return
            val rnd = Random(21)
            repeat(if (vibe.condition == Condition.CLEAR) 5 else 10) {
                val p = fill(Color.WHITE.alpha(strength * (.5f + rnd.nextFloat() * .5f)))
                p.maskFilter = blur(10f)
                val x = card.left + rnd.nextFloat() * card.width()
                val y = card.top + rnd.nextFloat() * card.height() * .55f
                val rw = card.width() * (.1f + rnd.nextFloat() * .16f)
                c.drawOval(RectF(x - rw, y - 7f, x + rw, y + 6f), p)
            }
        }

        fun weather() {
            val rnd = Random(vibe.photo.id)
            val area = card.width() * card.height()
            when (vibe.condition) {
                Condition.RAIN, Condition.STORM -> repeat((area / 520).toInt().coerceIn(24, 170)) {
                    val x = card.left + rnd.nextFloat() * (card.width() + 20)
                    val y = card.top + rnd.nextFloat() * card.height() - 6
                    val len = 6f + rnd.nextFloat() * 11
                    val p = stroke(.45f + rnd.nextFloat() * .5f)
                    p.shader = LinearGradient(x, y, x - len * .22f, y + len, Color.WHITE.alpha(0f), Color.WHITE.alpha(.18f + rnd.nextFloat() * .32f), Shader.TileMode.CLAMP)
                    c.drawLine(x, y, x - len * .22f, y + len, p)
                }
                Condition.SNOW -> repeat((area / 700).toInt().coerceIn(20, 130)) {
                    val r = .7f + rnd.nextFloat() * 1.7f
                    val p = fill(Color.WHITE.alpha(.35f + rnd.nextFloat() * .5f))
                    if (r > 1.6f) p.maskFilter = blur(1f)
                    c.drawCircle(card.left + rnd.nextFloat() * card.width(), card.top + rnd.nextFloat() * card.height(), r, p)
                }
                Condition.FOG -> repeat(4) {
                    val y = card.top + card.height() * (.35f + .18f * it)
                    val p = fill(Color.WHITE.alpha(if (night) .07f else .14f)).apply { maskFilter = blur(12f) }
                    c.drawOval(RectF(card.left - 30 + it * 25, y - 9, card.right - 40 + it * 22, y + 9), p)
                }
                else -> Unit
            }
        }

        /** Darkens the text areas only as much as this particular picture needs. */
        fun scrim() {
            if (style == Style.SKY && !night && vibe.condition <= Condition.PARTLY) return
            val target = .44f
            fun need(top: Float, bottom: Float): Float {
                // The brighter half decides: words sit on both sides.
                val l = max(luminance(card.left + 8, top, card.centerX(), bottom), luminance(card.centerX(), top, card.right - 8, bottom))
                return ((l - target) / l.coerceAtLeast(.01f) * 1.25f).coerceIn(0f, .7f)
            }
            val headerEnd = card.top + min(card.height() * .55f, 90f)
            val head = need(card.top + 4, card.top + min(card.height() * .4f, 60f))
            val low = card.top + card.height() * .74f
            val foot = max(need(card.top + card.height() * .52f, low), need(low, card.bottom - 3))
            val p = fill(Color.BLACK)
            p.shader = LinearGradient(0f, card.top, 0f, headerEnd + 20, intArrayOf(pal.dark.alpha(head + .05f), pal.dark.alpha(head), pal.dark.alpha(0f)), floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(card.left, card.top, card.right, headerEnd + 20, p)
            val from = card.top + card.height() * .3f
            p.shader = LinearGradient(0f, from, 0f, card.bottom, intArrayOf(pal.dark.alpha(0f), pal.dark.alpha(foot), pal.dark.alpha(foot + .05f)), floatArrayOf(0f, .38f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(card.left, from, card.right, card.bottom, p)
        }

        fun luminance(l: Float, t: Float, r: Float, b: Float): Float {
            var sum = 0.0
            for (i in 0 until 14) for (j in 0 until 6) {
                val x = ((l + (r - l) * (i + .5f) / 14) * density).toInt().coerceIn(0, out.width - 1)
                val y = ((t + (b - t) * (j + .5f) / 6) * density).toInt().coerceIn(0, out.height - 1)
                val px = out.getPixel(x, y)
                sum += (.2126 * Color.red(px) + .7152 * Color.green(px) + .0722 * Color.blue(px)) / 255
            }
            return (sum / 84).toFloat()
        }

        // ---- Layouts ----

        fun arcLayout() {
            when (room) {
                Room.STRIP -> {
                    // A narrow strip has no free middle; the arc would run into the words.
                    if (card.width() > 250) arc(card.width() * .17f, card.top + card.height() * .3f, card.bottom + 2, false)
                    header(centered = true)
                }
                Room.DOME -> {
                    val apex = card.top + card.height() * .47f
                    val inside = arc(card.width() * .405f, apex, card.bottom + 3, false)
                    header()
                    val bottom = if (showSong) card.bottom - 23 else card.bottom - 8
                    if (showSong) song(card.centerX(), card.bottom - 11, card.width() * .56f, 10.5f)
                    quote(vibe.quote, RectF(card.centerX() - card.width() * .3f, apex + 9, card.centerX() + card.width() * .3f, bottom), 14.5f, 10.5f, false, halfAt = inside)
                }
                Room.STACKED -> {
                    val large = card.height() > 190
                    val top = card.top + inset + titleSize + subSize + if (large) 20f else 11f
                    val songTop = if (showSong) card.bottom - 48 else card.bottom - 8
                    val base = top + (songTop - top) * if (large) .52f else .4f
                    arc(card.width() * .38f, top, base, true)
                    header()
                    if (showSong) pill()
                    val wide = card.width() > 230
                    quote(vibe.quote, RectF(card.left + 13, base - if (large) 8 else 4, card.right - 13, songTop), if (wide) 21f else 14f, 10.5f, wide)
                }
            }
        }

        fun glassLayout() {
            if (room == Room.STRIP) return header(centered = true)
            header()
            val panel = RectF(card).apply {
                inset(9f, 9f)
                top = if (room == Room.DOME) card.top + card.height() * .49f else max(card.top + card.height() * .5f, bottom - 150)
            }
            glass(panel, max(cardRadius - 9, 12f))
            val songSpace = if (showSong) 22f else 0f
            quote(vibe.quote, RectF(panel.left + 14, panel.top + 5, panel.right - 14, panel.bottom - 5 - songSpace), if (room == Room.STACKED) 21f else 15f, 10.5f, room == Room.STACKED && h >= 220)
            if (showSong) song(panel.centerX(), panel.bottom - 13, panel.width() - 36, 10.5f)
        }

        fun minimalLayout() {
            if (room == Room.STRIP) return header(centered = true)
            val x = card.right - inset
            val size = min(card.height() * .36f, 66f)
            val base = card.top + inset * .7f + size * .8f
            val t = vibe.temp
            if (t != null) {
                val p = text(light, size)
                val num = "\u200E" + minus(t) + "°"
                c.drawText(num, x - p.measureText(num), base, p)
            } else label(vibe.title, x, base, text(light, size * .8f), card.width() * .7f)
            label(sub(), x, base + subSize * 1.7f, text(regular, subSize * 1.1f, .88f), card.width() * .62f)
            // The hour sits opposite the number, quietly.
            val side = text(regular, subSize * 1.1f, .88f)
            if (t != null) c.drawText(vibe.title, card.left + inset, card.top + inset + subSize * .8f, side)
            icon(card.left + inset, card.top + inset + subSize * if (t != null) 2f else 0f, subSize * 1.3f)
            val songSpace = if (showSong) 22f else 0f
            val area = RectF(card.left + inset, base + subSize * 2.1f, x, card.bottom - inset * .6f - songSpace)
            quote(vibe.quote, area, if (room == Room.STACKED) 21f else 14f, 10.5f, room == Room.STACKED && h >= 220, atEnd = true)
            if (showSong) song(x, card.bottom - inset * .8f, card.width() * .7f, 10.5f, atEnd = true)
        }

        // ---- Pieces ----

        fun sub() = if (vibe.place.isNotBlank() && card.width() > 270 && (room != Room.STRIP || style == Style.GLASS || style == Style.MINIMAL)) "${vibe.subtitle} · ${vibe.place}" else vibe.subtitle

        fun header(centered: Boolean = false) {
            val right = card.right - inset
            val left = card.left + inset
            val base = if (centered) card.centerY() - subSize * .1f else card.top + inset + titleSize * .62f
            val sub = base + subSize * 1.55f
            val half = card.width() * .5f
            val tp = text(medium, titleSize)
            val sp = text(regular, subSize, .8f)
            label(vibe.title, right, base, tp, half)
            label(sub(), right, sub, sp, card.width() * .56f)
            vibe.temp?.let { t ->
                val num = text(light, titleSize * 1.08f)
                val unit = text(light, titleSize * .92f, .72f)
                val n = "\u200E" + minus(t)
                c.drawText(n, left, base, num)
                c.drawText("\u200E°C", left + num.measureText(n) + 1.5f, base, unit)
            }
            icon(left, if (vibe.temp != null) sub - subSize * .95f else base - titleSize * .8f, subSize * 1.25f)
        }

        /** The path of the sun, or of the moon at night. Returns the free half-width under it at a given height. */
        fun arc(half: Float, apex: Float, base: Float, fadeEnds: Boolean): (Float) -> Float {
            val sag = min(base - apex, half * .98f)
            val r = (half * half + sag * sag) / (2 * sag)
            val cx = card.centerX()
            val cy = apex + r
            val spread = asin((half / r).coerceAtMost(1f))
            val th = (min(card.height(), card.width() * .6f) * .082f).coerceIn(6f, 13f)
            val oval = RectF(cx - r, cy - r, cx + r, cy + r)
            val start = -90 - Math.toDegrees(spread.toDouble()).toFloat()
            val sweep = Math.toDegrees(spread * 2.0).toFloat()

            // Light gathered under the arc.
            // It stops at the inner edge, or the arc would show a seam.
            val dome = Path().apply { addArc(RectF(oval).apply { inset(th / 2, th / 2) }, start, sweep); close() }
            val inner = fill(Color.WHITE)
            val lit = when { style == Style.SKY && night -> .3f; style == Style.SKY -> .36f; night -> .1f; else -> .16f }
            val tone = if (vibe.part == DayPart.EVENING || vibe.part == DayPart.MORNING) pal.glow else Color.WHITE
            inner.shader = vertical(apex, base, tone.alpha(lit), tone.alpha(0f))
            c.drawPath(dome, inner)

            val margin = if (fadeEnds) .1f else .09f
            val t = vibe.progress.coerceIn(margin, 1 - margin)
            val angle = -spread + 2 * spread * t
            val x = cx + r * sin(angle)
            val y = cy - r * cos(angle)

            // Brightest beside the body, thinning toward the horizon.
            val end = if (fadeEnds) 0f else if (night) .1f else .3f
            val peak = if (night) .5f else .82f
            val far = if (night) .24f else .5f
            val stops = floatArrayOf(0f, min(.2f, t * .6f), t, max(.8f, 1 - (1 - t) * .6f), 1f)
            fun band(k: Float) = LinearGradient(
                cx - half, 0f, cx + half, 0f,
                floatArrayOf(end, far, peak, far, end).map { arcTone().alpha(it * k) }.toIntArray(), stops, Shader.TileMode.CLAMP,
            )
            val halo = stroke(th * 1.5f).apply { shader = band(.45f); maskFilter = blur(th * .7f) }
            c.drawArc(oval, start, sweep, false, halo)
            c.drawArc(oval, start, sweep, false, stroke(th).apply { shader = band(1f); strokeCap = Paint.Cap.BUTT })

            val glowR = th * 3.1f
            val glow = fill(Color.WHITE)
            glow.shader = RadialGradient(x, y, glowR, intArrayOf(pal.glow.alpha(.85f), pal.glow.alpha(.28f), pal.glow.alpha(0f)), floatArrayOf(.18f, .5f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(x, y, glowR, glow)
            val core = fill(pal.body)
            core.shader = RadialGradient(x, y, th * .84f, intArrayOf(if (vibe.part == DayPart.DAY) pal.body else Color.WHITE, pal.body), floatArrayOf(.2f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(x, y, th * .84f, core)
            return { at -> sqrt((r * r - (cy - at) * (cy - at)).coerceAtLeast(0f)) - th * 1.1f }
        }

        fun arcTone() = when (vibe.part) {
            DayPart.EVENING, DayPart.MORNING -> 0xFFFFEFD2.toInt()
            else -> Color.WHITE
        }

        /** Frosted glass: the scene behind it, shrunk and stretched until only colour is left. */
        fun glass(r: RectF, radius: Float) {
            val src = Rect((r.left * density).toInt(), (r.top * density).toInt(), (r.right * density).toInt(), (r.bottom * density).toInt())
            if (!src.intersect(0, 0, out.width, out.height)) return
            val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
            var level = Bitmap.createBitmap(out, src.left, src.top, src.width(), src.height())
            while (level.width > 24 && level.height > 6) {
                level = Bitmap.createScaledBitmap(level, max(level.width / 2, 1), max(level.height / 2, 1), true)
            }
            while (level.width < src.width() / 3) level = Bitmap.createScaledBitmap(level, level.width * 2, level.height * 2, true)
            val shape = Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) }
            c.withClip(shape) {
                drawBitmap(level, null, r, smooth)
                val veil = fill(Color.WHITE)
                veil.shader = vertical(r.top, r.bottom, Color.WHITE.alpha(.2f), Color.WHITE.alpha(.08f))
                drawRect(r, veil)
            }
            val dim = luminance(r.left + 4, r.top + 3, r.right - 4, r.bottom - 3)
            if (dim > .42f) c.drawPath(shape, fill(pal.dark.alpha(((dim - .42f) / dim).coerceIn(0f, .6f))))
            val edge = stroke(.8f)
            edge.shader = LinearGradient(r.left, r.top, r.right, r.bottom, intArrayOf(Color.WHITE.alpha(.55f), Color.WHITE.alpha(.1f), Color.WHITE.alpha(.3f)), null, Shader.TileMode.CLAMP)
            c.drawPath(shape, edge)
        }

        fun pill() {
            val p = text(regular, 12f, .95f)
            val line = songLine()
            val wide = min(p.measureText(line) + 50, card.width() - 28)
            val r = RectF(card.centerX() - wide / 2, card.bottom - 44, card.centerX() + wide / 2, card.bottom - 13)
            glass(r, r.height() / 2)
            song(card.centerX(), r.centerY() + 4.3f, wide - 30, 12f)
        }

        fun songLine() = "${vibe.song.title} · ${vibe.song.artist}"

        fun song(x: Float, baseline: Float, maxWidth: Float, size: Float, atEnd: Boolean = false) {
            val p = text(regular, size, .92f)
            val note = size * 1.05f
            val gap = size * .45f
            val line = TextUtils.ellipsize(songLine(), p, maxWidth - note - gap, TextUtils.TruncateAt.END).toString()
            val full = p.measureText(line) + gap + note
            val right = if (atEnd) x else x + full / 2
            note(right - note, baseline - note * .88f, note, p.color)
            c.drawText("\u200F$line", right - full, baseline, p)
        }

        fun quote(q: Quote, area: RectF, maxSize: Float, minSize: Float, withSource: Boolean, atEnd: Boolean = false, halfAt: ((Float) -> Float)? = null) {
            if (area.height() < minSize * 1.25f || area.width() < 40) return
            val sourceSize = 11f
            val source = q.source?.takeIf { withSource && area.height() > 58 }
            val room = area.height() - if (source != null) sourceSize * 1.9f else 0f
            var size = maxSize
            while (size >= minSize) {
                val p = text(regular, size)
                val layout = StaticLayout.Builder.obtain(q.text, 0, q.text.length, p, area.width().toInt())
                    .setTextDirection(TextDirectionHeuristics.RTL)
                    .setAlignment(if (atEnd) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER)
                    .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
                    .setLineSpacing(0f, .92f).setIncludePad(false).build()
                val limit = if (this.room == Room.STACKED) 3 else 2
                val y = if (atEnd) area.bottom - layout.height - (area.height() - room) else area.top + (room - layout.height) / 2
                val clear = halfAt == null || (0 until layout.lineCount).all { layout.getLineWidth(it) / 2 <= halfAt(y + layout.getLineTop(it) + size * .35f) }
                if (layout.lineCount <= limit && layout.height <= room && clear) {
                    c.withSave { translate(area.left, y); layout.draw(this) }
                    if (source != null) {
                        val sp = text(regular, sourceSize, .75f)
                        val sy = y + layout.height + sourceSize * 1.45f
                        val sx = if (atEnd) area.right - sp.measureText(source) else area.centerX() - sp.measureText(source) / 2
                        c.drawText(source, sx, sy, sp)
                    }
                    return
                }
                size -= .5f
            }
        }

        /** Right-aligned single line that never runs past [maxWidth]. */
        fun label(s: String, right: Float, baseline: Float, p: TextPaint, maxWidth: Float) {
            val t = TextUtils.ellipsize(s, p, maxWidth, TextUtils.TruncateAt.END).toString()
            c.drawText(t, right - p.measureText(t), baseline, p)
        }

        fun note(x: Float, y: Float, s: Float, color: Int) {
            val f = fill(color)
            c.withSave {
                translate(x, y); scale(s / 24, s / 24)
                drawOval(RectF(2f, 16.5f, 9.5f, 22.5f), f); drawOval(RectF(14f, 14f, 21.5f, 20f), f)
                val l = stroke(2f).apply { this.color = color }
                drawLine(8.6f, 19f, 8.6f, 5f, l); drawLine(20.6f, 17f, 20.6f, 2.6f, l)
                drawPath(Path().apply { moveTo(7.6f, 4.4f); lineTo(21.6f, 1.4f); lineTo(21.6f, 6f); lineTo(7.6f, 9f); close() }, f)
            }
        }

        /** Small line icon of the current weather, drawn on a 24-unit grid. */
        fun icon(x: Float, y: Float, s: Float) = c.withSave {
            translate(x, y); scale(s / 24, s / 24)
            val p = stroke(1.9f).apply { color = Color.WHITE.alpha(.88f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            fun sun(cx: Float, cy: Float, r: Float) {
                drawCircle(cx, cy, r, p)
                for (i in 0 until 8) {
                    val a = Math.PI * i / 4
                    val (dx, dy) = cos(a).toFloat() to sin(a).toFloat()
                    drawLine(cx + dx * (r + 2.6f), cy + dy * (r + 2.6f), cx + dx * (r + 4.8f), cy + dy * (r + 4.8f), p)
                }
            }
            fun moon() = drawPath(Path().apply {
                moveTo(20f, 14.5f); arcTo(RectF(3.5f, 3.5f, 20.5f, 20.5f), 20f, 232f)
                quadTo(8.5f, 9f, 12.5f, 13f); quadTo(15.5f, 16f, 20f, 14.5f); close()
            }, p)
            fun cloud(dy: Float = 0f) = drawPath(Path().apply {
                moveTo(7f, 19f + dy)
                arcTo(RectF(2f, 10f + dy, 11f, 19f + dy), 90f, 170f)
                arcTo(RectF(6f, 5f + dy, 17f, 16f + dy), 195f, 140f)
                arcTo(RectF(13f, 10f + dy, 22f, 19f + dy), 280f, 170f)
                close()
            }, p)
            when (vibe.condition) {
                Condition.CLEAR -> if (night) moon() else sun(12f, 12f, 4.6f)
                Condition.PARTLY, Condition.CLOUDY -> cloud()
                Condition.FOG -> for (i in 0..3) drawLine(if (i % 2 == 0) 3f else 6f, 5f + i * 4.6f, if (i % 2 == 0) 18f else 21f, 5f + i * 4.6f, p)
                Condition.RAIN -> { cloud(-4f); for (i in 0..2) drawLine(8f + i * 4.5f, 18.5f, 6.8f + i * 4.5f, 22.5f, p) }
                Condition.SNOW -> { cloud(-4f); for (i in 0..2) drawCircle(7.5f + i * 4.5f, 20.5f, .7f, p) }
                Condition.STORM -> { cloud(-4f); drawPath(Path().apply { moveTo(13f, 14.5f); lineTo(10f, 19f); lineTo(14f, 19f); lineTo(11f, 23.5f) }, p) }
            }
        }

        // ---- Paint helpers ----

        fun minus(t: Int) = if (t < 0) "−${-t}" else "$t"
        fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        fun stroke(width: Float) = fill(Color.WHITE).apply { style = Paint.Style.STROKE; strokeWidth = width }
        fun blur(r: Float) = BlurMaskFilter(r, BlurMaskFilter.Blur.NORMAL)
        fun vertical(y0: Float, y1: Float, a: Int, b: Int) = LinearGradient(0f, y0, 0f, y1, a, b, Shader.TileMode.CLAMP)
        fun text(face: android.graphics.Typeface?, size: Float, alpha: Float = 1f) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face; textSize = size; color = Color.WHITE.alpha(alpha)
            setShadowLayer(if (night) 2f else 3.5f, 0f, .5f, pal.dark.alpha(if (this@Scene.style == Style.SKY) .4f else .65f))
        }
    }
}
