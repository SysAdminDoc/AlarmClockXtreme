package com.sysadmindoc.alarmclock.receiver

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.domain.SchedulerHarness
import com.sysadmindoc.alarmclock.domain.SkippedOccurrences
import com.sysadmindoc.alarmclock.service.SkipPlaceNotice
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** When the "don't ring here" check is set, and that "Ring anyway" puts back the ring it took. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SkipPlaceReceiverTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var phone: SchedulerHarness
    /** Hours off, so the test never runs inside the minutes before the ring. */
    private val time = LocalTime.now().plusHours(5).withSecond(0).withNano(0)
    private val events = mockk<AlarmEventRepository>(relaxed = true)

    @Before
    fun setUp() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        phone = SchedulerHarness(app)
        val entryPoint = mockk<AlarmClockApp.AppEntryPoint>(relaxed = true)
        every { entryPoint.alarmRepository() } returns phone.repository
        every { entryPoint.alarmScheduler() } returns phone.scheduler
        every { entryPoint.alarmEventRepository() } returns events
        mockkStatic(EntryPointAccessors::class)
        every { EntryPointAccessors.fromApplication(any(), AlarmClockApp.AppEntryPoint::class.java) } returns entryPoint
    }

    @After
    fun tearDown() {
        phone.close()
        ShadowAlarmManager.reset()
    }

    @Test
    fun `the check is set three minutes before the ring and again for the next one`() = runBlocking {
        val alarm = phone.save(daily())
        assertEquals(alarm.nextTriggerTime - 3 * MINUTE, checkTime())

        phone.skip(alarm.id)

        val next = phone.rows.getValue(alarm.id).nextTriggerTime
        assertTrue(next > alarm.nextTriggerTime)
        assertEquals("one check, moved to the next ring", next - 3 * MINUTE, checkTime())
    }

    @Test
    fun `an alarm that is off, elsewhere or without a place gets no check`() = runBlocking {
        val alarm = phone.save(daily())
        phone.scheduler.cancel(alarm.id)
        assertNull("the alarm was switched off", checkTime())

        phone.save(daily().copy(skipPlaceEnabled = false))
        assertNull("the setting is off", checkTime())
        phone.save(daily().copy(skipPlaceLat = 0.0, skipPlaceLng = 0.0))
        assertNull("no place saved", checkTime())
    }

    @Test
    fun `a snoozed ring is never looked at`() = runBlocking {
        val alarm = phone.save(daily())
        phone.scheduler.scheduleSnoozeAt(alarm, System.currentTimeMillis() + 9 * MINUTE)
        assertNull(checkTime())
    }

    @Test
    fun `ring anyway puts the ring back and leaves it alone`() = runBlocking {
        val alarm = phone.save(daily())
        val ring = alarm.nextTriggerTime
        val earlier = LocalDateTime.now().plusHours(1)
        phone.skip(alarm.id)
        SkipPlaceNotice.post(app, alarm, ring, eventId = 12L, doneBefore = earlier, settings = AppSettings())

        tapRingAnyway()

        assertEquals("the ring it took away is back", ring, phone.rows.getValue(alarm.id).nextTriggerTime)
        assertNull("the same ring was going to be looked at again", checkTime())
        assertEquals("a skip from before is kept", earlier, SkippedOccurrences.find(app, alarm.id))
        assertEquals("the notice stayed up", 0, notices().size())
        coVerify { events.delete(12L) }

        // The day after is looked at as usual.
        SkipPlaceReceiver.sync(app, alarm, ring + 24 * 60 * MINUTE, snoozedRing = false)
        assertEquals(ring + (24 * 60 - 3) * MINUTE, checkTime())
    }

    @Test
    fun `ring anyway puts back the changed time of a changed ring`() = runBlocking {
        val saved = phone.save(daily())
        val normal = saved.nextTriggerTime
        phone.scheduler.changeNextRing(saved, time.plusMinutes(40))
        val alarm = phone.rows.getValue(saved.id)
        val ring = alarm.nextTriggerTime
        assertTrue("the next ring wasn't changed", ring != normal)
        phone.skip(alarm.id)
        assertEquals("the skip takes the change with it", "", phone.rows.getValue(alarm.id).oneOffRingAt)
        SkipPlaceNotice.post(app, alarm, ring, eventId = 12L, doneBefore = null, settings = AppSettings())

        tapRingAnyway()

        val back = phone.rows.getValue(alarm.id)
        assertEquals("it went back to the normal time", ring, back.nextTriggerTime)
        assertEquals(alarm.oneOffRingAt, back.oneOffRingAt)
        assertNull("the same ring was going to be looked at again", checkTime())
    }

    @Test
    fun `ring anyway switches a one-time alarm on again`() = runBlocking {
        val tomorrow = LocalDate.now().plusDays(1)
        val alarm = phone.save(
            daily().copy(repeatDays = emptySet(), specificDate = tomorrow.toString())
        )
        val ring = alarm.nextTriggerTime
        // What the skip leaves of a one-time alarm.
        phone.repository.setEnabled(alarm.id, false, 0L)
        phone.scheduler.cancel(alarm.id, keepFollowUps = true)
        SkipPlaceNotice.post(app, alarm, ring, eventId = 0L, doneBefore = null, settings = AppSettings())

        tapRingAnyway()

        val back = phone.rows.getValue(alarm.id)
        assertTrue(back.isEnabled)
        assertEquals(at(tomorrow.atTime(time)), back.nextTriggerTime)
        coVerify(exactly = 0) { events.delete(any<Long>()) }
    }

    @Test
    fun `ring anyway leaves a repeating alarm off that was switched off since`() = runBlocking {
        val alarm = phone.save(daily())
        SkipPlaceNotice.post(app, alarm, alarm.nextTriggerTime, 1L, null, AppSettings())
        phone.repository.setEnabled(alarm.id, false, 0L)
        phone.scheduler.cancel(alarm.id)

        tapRingAnyway()

        assertFalse(phone.rows.getValue(alarm.id).isEnabled)
        assertTrue(shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty())
    }

    @Test
    fun `ring anyway after the time has passed sets nothing`() = runBlocking {
        val alarm = phone.save(daily())
        SkipPlaceNotice.post(app, alarm, System.currentTimeMillis() - MINUTE, 1L, null, AppSettings())
        tapRingAnyway()
        assertEquals(alarm.nextTriggerTime, phone.rows.getValue(alarm.id).nextTriggerTime)
        coVerify(exactly = 0) { events.delete(any<Long>()) }
    }

    @Test
    fun `the notice names the alarm and hides the name when asked to`() {
        SkipPlaceNotice.post(app, daily().copy(label = "Gym"), RING, 1L, null, AppSettings())
        assertTrue(noticeText().startsWith("Gym won’t ring at "))
        SkipPlaceNotice.post(
            app, daily().copy(label = "Gym"), RING, 1L, null, AppSettings(hideAlarmLabelsOnPublicSurfaces = true)
        )
        assertFalse("Gym" in noticeText())
    }

    private fun daily() = Alarm(
        id = 31L, hour = time.hour, minute = time.minute, isEnabled = true, repeatDays = DayOfWeek.entries.toSet(),
        skipPlaceEnabled = true, skipPlaceLat = 51.5, skipPlaceLng = -0.125
    )

    private fun checkTime(): Long? = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .filter { it.operation?.let { op -> shadowOf(op).savedIntent.action } == SkipPlaceReceiver.ACTION_CHECK }
        .also { assertTrue("more than one check", it.size <= 1) }
        .firstOrNull()?.triggerAtMs

    private fun notices() = shadowOf(app.getSystemService(NotificationManager::class.java))

    private fun noticeText(): String =
        notices().getNotification(SkipPlaceNotice.notificationId(31L)).extras.getCharSequence("android.text").toString()

    private suspend fun tapRingAnyway() {
        val action = notices().getNotification(SkipPlaceNotice.notificationId(31L)).actions.single()
        assertEquals(app.getString(R.string.skip_place_ring_anyway), action.title)
        val sent = shadowOf(action.actionIntent).savedIntent
        SkipPlaceReceiver.ringAnyway(app, sent)
    }

    private fun at(time: LocalDateTime) = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private companion object {
        const val MINUTE = 60_000L
        const val RING = 1_800_000_000_000L
    }
}
