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
    fun `weekly alarms keep their old labels`() {
        assertEquals("Once", Alarm().repeatLabel(context))
        assertEquals(
            "Weekend",
            Alarm(repeatDays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)).repeatLabel(context)
        )
    }
}
