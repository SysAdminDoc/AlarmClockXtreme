package com.sysadmindoc.alarmclock.service

import android.app.AlarmManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.receiver.WakeConfirmReceiver
import com.sysadmindoc.alarmclock.ui.onboarding.OnboardingTestAlarm
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** These three used a weaker call that some phones move by a few minutes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReRingsAreAlarmClockAlarmsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val at = System.currentTimeMillis() + 5 * 60_000L

    @Before
    fun setUp() = ShadowAlarmManager.setCanScheduleExactAlarms(true)

    @After
    fun tearDown() = ShadowAlarmManager.reset()

    @Test
    fun `the wake check's second ring is an alarm, its question isn't`() = runTest {
        val alarm = Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmEnabled = true, wakeConfirmDelayMinutes = 10)
        WakeConfirmReceiver.schedule(context, alarm, "fire-42", 1_000L, 0)
        assertNull("the question would show as the phone's next alarm", alarms.scheduledAlarms.single().alarmClockInfo)
        WakeConfirmReceiver.cancel(context, 42L)

        WakeConfirmReceiver().handlePrompt(context, entryPoint(alarm), 42L, "fire-42", 1_000L, 0, testRun = false)

        val ring = alarms.scheduledAlarms.single()
        assertEquals(WakeConfirmReceiver.ACTION_REFIRE, shadowOf(ring.operation).savedIntent.action)
        assertEquals(ring.triggerAtMs, ring.alarmClockInfo?.triggerTime)
        assertNotNull(ring.alarmClockInfo?.showIntent)
    }

    @Test
    fun `confirming takes the second ring off the phone's next-alarm display`() = runTest {
        val alarm = Alarm(id = 42L, hour = 7, minute = 0, wakeConfirmEnabled = true)
        WakeConfirmReceiver().handlePrompt(context, entryPoint(alarm), 42L, "fire-42", 1_000L, 0, testRun = false)

        WakeConfirmReceiver.confirm(context, 42L)

        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun `a snoozed test rings as an alarm`() {
        assertTrue(AlarmTestRun.scheduleSnooze(context, 5L, 1_000L, "fire", at))

        assertEquals(at, alarms.scheduledAlarms.single().alarmClockInfo?.triggerTime)
    }

    @Test
    fun `the welcome screen's test rings as an alarm`() {
        assertTrue(OnboardingTestAlarm.schedule(context).isSuccess)

        assertNotNull(alarms.scheduledAlarms.single().alarmClockInfo)
    }

    @Test
    fun `without exact alarms a snoozed test still rings, only less exactly`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        assertTrue(AlarmTestRun.scheduleSnooze(context, 5L, 1_000L, "fire", at))

        val ring = alarms.scheduledAlarms.single()
        assertEquals(at, ring.triggerAtMs)
        assertNull(ring.alarmClockInfo)
    }

    private fun entryPoint(alarm: Alarm): AlarmClockApp.AppEntryPoint {
        val repository = mockk<AlarmRepository> { coEvery { getById(any()) } returns alarm }
        val preferences = mockk<PreferencesManager> { coEvery { getCurrentSettings() } returns AppSettings() }
        return mockk {
            every { alarmRepository() } returns repository
            every { alarmIncidentRepository() } returns mockk(relaxed = true)
            every { preferencesManager() } returns preferences
        }
    }
}
