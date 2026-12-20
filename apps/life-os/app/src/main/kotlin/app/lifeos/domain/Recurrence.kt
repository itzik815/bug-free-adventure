package app.lifeos.domain

import app.lifeos.data.RecurringEntity
import app.lifeos.data.Repeat
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

object Recurrence {
    /** Next firing of a reminder at or after [now]; null when a one-off reminder has passed. */
    fun nextFire(at: Long, repeat: Repeat, now: Long, zone: ZoneId): Long? {
        if (at >= now) return at
        if (repeat == Repeat.NONE) return null
        var t: ZonedDateTime = Instant.ofEpochMilli(at).atZone(zone)
        val base = t
        var i = 0L
        while (t.toInstant().toEpochMilli() < now) {
            i++
            t = when (repeat) {
                Repeat.DAILY -> base.plusDays(i)
                Repeat.WEEKLY -> base.plusWeeks(i)
                Repeat.MONTHLY -> base.plusMonths(i)
                Repeat.YEARLY -> base.plusYears(i)
                Repeat.NONE -> return null
            }
        }
        return t.toInstant().toEpochMilli()
    }

    fun yyyymm(m: YearMonth) = m.year * 100 + m.monthValue

    /** Months for which a recurring charge still needs a transaction, up to and including [current]. */
    fun monthsDue(r: RecurringEntity, current: YearMonth, todayDayOfMonth: Int): List<YearMonth> {
        if (!r.active) return emptyList()
        val start = if (r.lastGeneratedMonth == 0) current.minusMonths(1) // never generated: start from this month
        else YearMonth.of(r.lastGeneratedMonth / 100, r.lastGeneratedMonth % 100)
        val out = ArrayList<YearMonth>()
        var m = start.plusMonths(1)
        while (!m.isAfter(current)) {
            if (m.isBefore(current) || todayDayOfMonth >= r.dayOfMonth) out += m
            m = m.plusMonths(1)
        }
        return out
    }
}
