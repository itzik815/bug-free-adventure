package app.myvibe.render

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import app.myvibe.domain.Condition
import app.myvibe.domain.DayPart

/** Colours of one scene, top to bottom, plus the sun or moon that lights it. */
data class Palette(val top: Int, val mid: Int, val bottom: Int, val body: Int, val glow: Int, val dark: Int) {
    companion object {
        private fun c(hex: String) = Color.parseColor(hex)

        fun of(part: DayPart, condition: Condition): Palette {
            val base = when (part) {
                DayPart.MORNING -> Palette(c("#6F86C4"), c("#E9A9A6"), c("#FFCF8E"), c("#FFF0C2"), c("#FFC870"), c("#2A2442"))
                DayPart.DAY -> Palette(c("#4AB4FF"), c("#55BDFF"), c("#7CCFFF"), c("#FFDD4F"), c("#FFD23A"), c("#0B3358"))
                DayPart.EVENING -> Palette(c("#7A6E96"), c("#CB8C6C"), c("#FF9D47"), c("#FFF3CF"), c("#FFC25C"), c("#3A1E2C"))
                DayPart.NIGHT -> Palette(c("#000000"), c("#04060D"), c("#0B1120"), c("#EDF2F8"), c("#BFD0E6"), c("#000000"))
            }
            val night = part == DayPart.NIGHT
            val (tint, amount) = when (condition) {
                Condition.CLEAR -> return base
                Condition.PARTLY -> c("#9FB2C6") to .12f
                Condition.CLOUDY -> c("#7D8C9C") to .5f
                Condition.FOG -> c("#A3ADB6") to .62f
                Condition.RAIN -> c("#40566E") to .62f
                Condition.SNOW -> c("#9DB4CE") to .62f
                Condition.STORM -> c("#20283C") to .78f
            }
            val a = if (night) amount * .3f else amount
            fun mix(color: Int, k: Float = a) = ColorUtils.blendARGB(color, tint, k)
            return Palette(
                mix(base.top), mix(base.mid), mix(base.bottom),
                ColorUtils.blendARGB(base.body, Color.WHITE, a * .6f), mix(base.glow, a * .5f), mix(base.dark, a * .4f),
            )
        }
    }
}

internal fun Int.alpha(a: Float) = ColorUtils.setAlphaComponent(this, (a.coerceIn(0f, 1f) * 255).toInt())
