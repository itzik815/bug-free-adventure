package app.myvibe.domain

import app.myvibe.domain.Condition.CLEAR
import app.myvibe.domain.Condition.CLOUDY
import app.myvibe.domain.Condition.FOG
import app.myvibe.domain.Condition.PARTLY
import app.myvibe.domain.Condition.RAIN
import app.myvibe.domain.Condition.SNOW
import app.myvibe.domain.Condition.STORM
import app.myvibe.domain.DayPart.DAY
import app.myvibe.domain.DayPart.EVENING
import app.myvibe.domain.DayPart.MORNING
import app.myvibe.domain.DayPart.NIGHT

/** A bundled landscape. [focus] is the height (0 top, 1 bottom) to keep when a wide widget crops it. */
data class Photo(val id: Int, val parts: Set<DayPart>, val conditions: Set<Condition>, val focus: Float) {
    val asset get() = "photos/$id.webp"
}

object Photos {
    private val LIGHT = setOf(MORNING, DAY)
    private val DARK = setOf(EVENING, NIGHT)
    private val FAIR = setOf(CLEAR, PARTLY)
    private val GREY = setOf(PARTLY, CLOUDY)
    private fun p(id: Int, parts: Set<DayPart>, c: Set<Condition>, focus: Float = .5f) = Photo(id, parts, c, focus)

    val all = listOf(
        p(787, setOf(MORNING), FAIR, .45f), p(583, setOf(MORNING), FAIR + CLOUDY, .45f), p(830, setOf(MORNING), FAIR, .5f),
        p(1037, setOf(MORNING), FAIR, .4f), p(866, setOf(MORNING), FAIR + SNOW, .55f), p(544, setOf(MORNING), setOf(CLOUDY, FOG), .6f),
        p(599, setOf(MORNING), setOf(CLOUDY, FOG), .45f), p(918, setOf(MORNING), GREY, .35f),
        p(849, setOf(DAY), FAIR, .5f), p(871, setOf(DAY), setOf(CLEAR), .5f), p(872, setOf(DAY), FAIR, .5f),
        p(374, setOf(DAY), FAIR, .5f), p(717, setOf(DAY), setOf(PARTLY), .4f), p(970, setOf(DAY), GREY, .5f),
        p(482, setOf(DAY), GREY, .4f), p(984, LIGHT, setOf(CLOUDY), .4f), p(1018, LIGHT, setOf(CLOUDY, FOG, RAIN), .5f),
        p(715, setOf(EVENING), FAIR, .4f), p(788, setOf(EVENING), FAIR + CLOUDY, .35f), p(896, setOf(EVENING), FAIR, .45f),
        p(902, setOf(EVENING), GREY, .45f), p(987, setOf(EVENING), FAIR, .45f), p(994, setOf(EVENING), setOf(CLEAR), .4f),
        p(705, setOf(EVENING), GREY, .4f), p(794, setOf(EVENING), setOf(CLOUDY, RAIN), .45f),
        p(869, setOf(NIGHT), FAIR, .5f), p(831, setOf(NIGHT), setOf(CLEAR), .6f), p(884, setOf(NIGHT), FAIR, .3f),
        p(683, setOf(NIGHT), setOf(CLEAR), .5f), p(769, setOf(NIGHT), FAIR, .7f), p(723, setOf(NIGHT), GREY + FOG, .4f),
        p(907, setOf(NIGHT), setOf(CLOUDY, RAIN, FOG), .35f),
        p(171, DARK, setOf(RAIN), .5f), p(178, LIGHT, setOf(RAIN), .4f), p(542, LIGHT, setOf(RAIN, STORM), .35f),
        p(688, LIGHT, setOf(RAIN), .45f), p(189, LIGHT, setOf(RAIN), .5f),
        p(634, LIGHT + EVENING, setOf(FOG), .6f), p(932, DayPart.entries.toSet(), setOf(FOG), .4f), p(989, LIGHT, setOf(FOG), .7f),
        p(730, LIGHT, setOf(SNOW), .6f), p(559, LIGHT, setOf(SNOW), .4f), p(423, DayPart.entries.toSet(), setOf(SNOW), .6f),
        p(377, setOf(NIGHT), setOf(SNOW), .55f), p(676, LIGHT + EVENING, setOf(SNOW), .4f),
        p(149, DARK, setOf(STORM), .7f), p(990, LIGHT + EVENING, setOf(STORM), .4f), p(1019, DARK, setOf(STORM, RAIN), .4f),
    )

    fun of(part: DayPart, c: Condition) = all.filter { part in it.parts && c in it.conditions }
}
