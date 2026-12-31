package com.sysadmindoc.alarmclock.ui.alarmlist

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek

/** The alarm card names a monthly schedule instead of falling back to "Once" (#66). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MonthlyRepeatLabelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a monthly alarm shows its day of the month`() {
        assertEquals("Monthly, day 15", Alarm(monthlyDay = 15).repeatLabel(context))
    }

    @Test
    fun `the last day choice reads as last day`() {
        assertEquals("Monthly, last day", Alarm(monthlyDay = Alarm.MONTHLY_LAST_DAY).repeatLabel(context))
    }

    @Test
    fun `a cycle without weekday picks is named by the cycle`() {
        fun label(key: String, days: Set<DayOfWeek> = emptySet()) = Alarm(
            shiftPattern = key, shiftPatternStartDate = "2026-12-28", repeatDays = days
        ).repeatLabel(context)

        assertEquals("Every 3 days", label("CYCLE:1-2"))
        assertEquals("4 on, 3 off", label("CYCLE:4-3"))
        assertEquals("2-2-3 cycle", label("CYCLE:2-2-3"))
        assertEquals("Panama", label("PANAMA"))
        assertEquals("Weekend", label("CYCLE:1-2", setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)))
    }

    @Test
    fun `weekly alarms keep their old labels`() {
        assertEquals("Once", Alarm().repeatLabel(context))
        assertEquals(
            "Weekend",
            Alarm(repeatDays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)).repeatLabel(context)
        )
    }
}
