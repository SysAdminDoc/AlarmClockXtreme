package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import java.time.LocalDate
import java.time.YearMonth

/** Monthly repeat (#66): a day of the month, or the month's last day. */
object MonthlySchedule {
    /**
     * The ring date in [month]. A day past the month's end (the 31st in April,
     * the 30th in February) falls on the month's last day rather than skipping
     * the month, which is what people mean by "rent on the 31st".
     */
    fun dateIn(month: YearMonth, monthlyDay: Int): LocalDate {
        val length = month.lengthOfMonth()
        val day = if (monthlyDay >= Alarm.MONTHLY_LAST_DAY) length else monthlyDay.coerceIn(1, length)
        return month.atDay(day)
    }
}
