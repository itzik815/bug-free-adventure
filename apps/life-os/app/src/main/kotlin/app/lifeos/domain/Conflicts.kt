package app.lifeos.domain

/** Something occupying time: an event, or a task with a due time (assumed 30 minutes). */
data class TimeBlock(val key: String, val title: String, val start: Long, val end: Long)

data class Conflict(val a: TimeBlock, val b: TimeBlock)

object Conflicts {
    /** All overlapping pairs (touching end-to-start is not a conflict). O(n log n + k). */
    fun find(blocks: List<TimeBlock>): List<Conflict> {
        val sorted = blocks.filter { it.end > it.start }.sortedBy { it.start }
        val out = ArrayList<Conflict>()
        val active = ArrayList<TimeBlock>()
        for (b in sorted) {
            active.removeAll { it.end <= b.start }
            for (a in active) out += Conflict(a, b)
            active += b
        }
        return out
    }

    /** Free windows of at least [minMinutes] between [dayStart] and [dayEnd]. */
    fun freeSlots(blocks: List<TimeBlock>, dayStart: Long, dayEnd: Long, minMinutes: Int): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var cursor = dayStart
        for (b in blocks.filter { it.end > dayStart && it.start < dayEnd }.sortedBy { it.start }) {
            if (b.start - cursor >= minMinutes * 60_000L) out += cursor to b.start
            if (b.end > cursor) cursor = b.end
        }
        if (dayEnd - cursor >= minMinutes * 60_000L) out += cursor to dayEnd
        return out
    }
}
