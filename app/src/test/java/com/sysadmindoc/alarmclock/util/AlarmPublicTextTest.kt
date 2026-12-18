package com.sysadmindoc.alarmclock.util

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class AlarmPublicTextTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `required alarm label hides configured labels`() {
        assertEquals(
            "Alarm",
            AlarmPublicText.requiredAlarmLabel(context, "Medication", hideLabel = true)
        )
    }

    @Test
    fun `optional alarm label preserves blank labels unless hidden`() {
        assertEquals("", AlarmPublicText.optionalAlarmLabel(context, "", hideLabel = false))
        assertEquals("Alarm", AlarmPublicText.optionalAlarmLabel(context, "", hideLabel = true))
    }

    @Test
    fun `firing notification uses time fallback only when labels are visible`() {
        assertEquals(
            "6:30 AM",
            AlarmPublicText.firingNotificationText(context, "", "6:30 AM", hideLabel = false)
        )
        assertEquals(
            "Alarm",
            AlarmPublicText.firingNotificationText(context, "Medication", "6:30 AM", hideLabel = true)
        )
    }

    @Test
    fun `wake confirmation omits private labels`() {
        assertEquals("Awake check: Gym", AlarmPublicText.wakeConfirmTitle(context, "Gym", hideLabel = false))
        assertEquals("Are you awake?", AlarmPublicText.wakeConfirmTitle(context, "Gym", hideLabel = true))
    }

    @Test
    fun `wake confirmation text counts the re-rings left`() {
        assertEquals(
            "Confirm within 60s or the alarm rings again (2 left).",
            AlarmPublicText.wakeConfirmText(context, waitSeconds = 60, remainingAttempts = 2)
        )
        assertEquals(
            "Final check. Confirm within 60s.",
            AlarmPublicText.wakeConfirmText(context, waitSeconds = 60, remainingAttempts = 0)
        )
    }

    @Test
    fun `quick settings subtitle uses neutral copy when hidden`() {
        assertEquals("Doctor", AlarmPublicText.quickSettingsSubtitle(context, "Doctor", hideLabel = false))
        assertEquals("Next alarm", AlarmPublicText.quickSettingsSubtitle(context, "Doctor", hideLabel = true))
    }

    @Test
    fun `guardian text names the alarm that was not dismissed`() {
        val message = GuardianEscalationPolicy.buildMessage(context, "Work alarm")

        assertTrue(message.contains("Work alarm"))
        assertTrue(message.contains("was not dismissed"))
    }
}
