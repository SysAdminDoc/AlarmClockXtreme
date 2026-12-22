package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Monthly and multi-week repeat date math (pure LocalDate, DST/leap-year safe). */
object MonthlySchedule {
    /**
     * The ring date in [month] for day-of-month recurrence (#66). A day past
     * the month's end (the 31st in April, the 30th in February) falls on the
     * month's last day rather than skipping the month.
     */
    fun dateIn(month: YearMonth, monthlyDay: Int): LocalDate {
        val length = month.lengthOfMonth()
        val day = if (monthlyDay >= Alarm.MONTHLY_LAST_DAY) length else monthlyDay.coerceIn(1, length)
        return month.atDay(day)
    }

    /**
     * The Nth weekday (1st..4th, or last when [ordinal] >= [Alarm.MONTHLY_ORDINAL_LAST])
     * of [month]. Every month has at least 4 of every weekday and a last weekday.
     */
    fun nthWeekdayIn(month: YearMonth, ordinal: Int, dayOfWeek: DayOfWeek): LocalDate {
        return if (ordinal >= Alarm.MONTHLY_ORDINAL_LAST) {
            month.atEndOfMonth().with(TemporalAdjusters.previousOrSame(dayOfWeek))
        } else {
            val safeOrdinal = ordinal.coerceIn(1, 4)
            month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(safeOrdinal, dayOfWeek))
        }
    }

    /** Resolves the monthly occurrence date for [alarm] in [month], or null if not monthly. */
    fun dateFor(month: YearMonth, alarm: Alarm): LocalDate? = when {
        alarm.hasMonthlyWeekdayRule -> nthWeekdayIn(
            month = month,
            ordinal = alarm.monthlyWeekdayOrdinal,
            dayOfWeek = DayOfWeek.of(alarm.monthlyWeekday)
        )
        alarm.monthlyDay > 0 -> dateIn(month, alarm.monthlyDay)
        else -> null
    }

    /**
     * Returns true when [candidateDate] falls in an active ISO Monday-anchored
     * week for an "every [intervalWeeks] weeks" cadence starting at [anchorDate].
     * Pure [LocalDate] arithmetic avoids DST 23h/25h day drift.
     */
    fun matchesWeekInterval(
        anchorDate: LocalDate,
        candidateDate: LocalDate,
        intervalWeeks: Int
    ): Boolean {
        val safeInterval = intervalWeeks.coerceAtLeast(1).toLong()
        if (safeInterval == 1L) return true
        val anchorWeekStart = anchorDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val candidateWeekStart = candidateDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weeksBetween = ChronoUnit.WEEKS.between(anchorWeekStart, candidateWeekStart)
        return Math.floorMod(weeksBetween, safeInterval) == 0L
    }
}
