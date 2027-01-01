package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.CalendarEvent
import com.sysadmindoc.alarmclock.data.repository.CalendarRepository
import com.sysadmindoc.alarmclock.data.repository.HolidayRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmReceiver
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmSnapshot
import com.sysadmindoc.alarmclock.receiver.AlarmReceiver
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.widget.WidgetUpdater
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.worker.CalendarAutoAlarmWorker
import com.sysadmindoc.alarmclock.worker.FireWatchdogWorker
import com.sysadmindoc.alarmclock.worker.WeatherPrefetchWorker
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.time.DayOfWeek
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// 26 is the oldest Android the app installs on.
@Config(sdk = [26, 30], application = Application::class)
class AlarmSchedulerTest {
    private lateinit var context: Context
    private lateinit var repository: AlarmRepository
    private lateinit var calculator: NextAlarmCalculator
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var holidayRepository: HolidayRepository
    private lateinit var incidentRepository: AlarmIncidentRepository
    private lateinit var weatherRepository: com.sysadmindoc.alarmclock.data.repository.WeatherRepository
    private lateinit var workManager: WorkManager
    private lateinit var calendarRepository: CalendarRepository
    private lateinit var scheduler: AlarmScheduler

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        repository = mockk(relaxed = true)
        calculator = mockk()
        preferencesManager = mockk()
        holidayRepository = mockk()
        incidentRepository = mockk(relaxed = true)
        workManager = mockk(relaxed = true)
        calendarRepository = mockk()
        every { calendarRepository.hasReadPermission() } returns false

        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every { workManager.cancelUniqueWork(any()) } returns mockk<Operation>(relaxed = true)

        mockkObject(WidgetUpdater)
        every { WidgetUpdater.requestUpdate(any()) } just Runs

        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
        coEvery { holidayRepository.isHoliday(any()) } returns false

        weatherRepository = mockk(relaxed = true)
        every { weatherRepository.getCachedWeather() } returns null

        scheduler = AlarmScheduler(
            context = context,
            repository = repository,
            calculator = calculator,
            preferencesManager = preferencesManager,
            holidayRepository = holidayRepository,
            alarmIncidentRepository = incidentRepository,
            weatherRepository = weatherRepository,
            calendarRepository = calendarRepository
        )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun scheduleFutureAlarmWritesNextTriggerAndRegistersAlarmClock() = runTest {
        val triggerTime = System.currentTimeMillis() + 15 * 60_000L
        val alarm = enabledAlarm(id = 42L)
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime

        scheduler.schedule(alarm, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(42L, triggerTime) }
        assertEquals(
            1,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.size
        )
    }

    @Test
    fun scheduleFutureAlarmCanHideStatusIconWithExactIdleRegistration() = runTest {
        val triggerTime = System.currentTimeMillis() + 15 * 60_000L
        val alarm = enabledAlarm(id = 44L)
        every { preferencesManager.getCachedSettings() } returns
            AppSettings(showAlarmClockIcon = false)
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime

        scheduler.schedule(alarm, requestWidgetUpdate = false)

        val scheduledAlarm = shadowOf(context.getSystemService(AlarmManager::class.java))
            .scheduledAlarms
            .single()
        assertEquals(null, scheduledAlarm.alarmClockInfo)
        assertTrue(scheduledAlarm.isAllowWhileIdle)
        verify {
            incidentRepository.recordAsync(
                alarmId = 44L,
                fireId = any(),
                scheduledAt = triggerTime,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_SCHEDULE,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "SET_EXACT_ALLOW_WHILE_IDLE",
                source = "AlarmScheduler"
            )
        }
    }

    @Test
    fun scheduleSnoozeAtPersistsSelectedTriggerAndRegistersAlarmClock() = runTest {
        val target = System.currentTimeMillis() + 15 * 60_000L
        val alarm = enabledAlarm(id = 43L)

        scheduler.scheduleSnoozeAt(alarm, target)

        coVerify { repository.updateNextTrigger(43L, target) }
        assertEquals(
            1,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.size
        )
    }

    // #73/#75: without this nothing refreshed the forecast overnight, so the
    // ringing screen and the announcement had no weather in the morning.
    @Test
    fun armingAnAlarmRefreshesTheWeatherHalfAnHourBeforeItRings() = runTest {
        val triggerTime = System.currentTimeMillis() + 8 * 60 * 60_000L
        val withCity = AppSettings(lastKnownLatitude = 45.51, lastKnownLongitude = -122.68)
        coEvery { preferencesManager.getCurrentSettings() } returns withCity
        every { preferencesManager.getCachedSettings() } returns withCity
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        val request = slot<OneTimeWorkRequest>()

        scheduler.schedule(enabledAlarm(id = 42L), requestWidgetUpdate = false)

        verify {
            workManager.enqueueUniqueWork("weather_prefetch_42", ExistingWorkPolicy.REPLACE, capture(request))
        }
        val spec = request.captured.workSpec
        assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
        assertEquals(triggerTime, spec.input.getLong(WeatherPrefetchWorker.KEY_TRIGGER_AT, 0L))
        val expectedDelay = triggerTime - WeatherPrefetchWorker.LEAD_MILLIS - System.currentTimeMillis()
        assertTrue(
            "the refresh runs about half an hour ahead, was ${spec.initialDelay}",
            abs(spec.initialDelay - expectedDelay) < 60_000L
        )
    }

    @Test
    fun cancellingAnAlarmDropsItsWeatherRefresh() {
        scheduler.cancel(42L)

        verify { workManager.cancelUniqueWork("weather_prefetch_42") }
    }

    @Test
    fun cancelRemovesFollowUpWorkersAndRequestsWidgetRefresh() {
        scheduler.cancel(42L)

        verify { workManager.cancelUniqueWork("hue_sunrise_42") }
        verify { workManager.cancelUniqueWork("guardian_42") }
        verify { workManager.cancelUniqueWork("wake_confirm_42") }
        verify { WidgetUpdater.requestUpdate(context) }
    }

    @Test
    fun cancelThatKeepsFollowUpsLeavesTheLastRingsChecksAndClearsItsSnoozeCount() {
        AlarmRuntimeState.setSnoozeCount(context, 42L, 2)

        scheduler.cancel(42L, keepFollowUps = true)

        verify { workManager.cancelUniqueWork("hue_sunrise_42") }
        verify(exactly = 0) { workManager.cancelUniqueWork("guardian_42") }
        verify(exactly = 0) { workManager.cancelUniqueWork("wake_confirm_42") }
        assertEquals(0, AlarmRuntimeState.snoozeCount(context, 42L))
    }

    @Test
    fun cancelLeavesADisarmedRowInTheIncidentLog() = runTest {
        every { calculator.calculate(any<Alarm>(), any()) } returns
            System.currentTimeMillis() + 15 * 60_000L
        scheduler.schedule(enabledAlarm(id = 42L), requestWidgetUpdate = false)
        assertTrue(scheduler.isArmed(42L))

        scheduler.cancel(42L)
        // Deleting it again, or turning off an alarm already off, adds nothing.
        scheduler.cancel(42L)

        assertFalse(scheduler.isArmed(42L))
        verify(exactly = 1) {
            incidentRepository.recordAsync(
                alarmId = 42L,
                fireId = any(),
                scheduledAt = 0L,
                eventAt = any(),
                type = AlarmIncidentEvent.TYPE_SCHEDULE,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = AlarmIncidentEvent.REASON_CANCELLED,
                source = "AlarmScheduler"
            )
        }
    }

    @Test
    fun cancellingAnAlarmThatWasNeverArmedLogsNothing() {
        scheduler.cancel(48L)

        verify(exactly = 0) {
            incidentRepository.recordAsync(
                alarmId = 48L,
                fireId = any(),
                scheduledAt = any(),
                eventAt = any(),
                type = any(),
                status = any(),
                reasonCode = AlarmIncidentEvent.REASON_CANCELLED,
                source = any()
            )
        }
    }

    /**
     * Stubs the calculator like the real one: the next ring strictly after
     * the time it's asked from. [duringPause] before [pauseEnd], [afterPause]
     * from it on.
     */
    private fun ringsAroundPause(pauseEnd: Long, duringPause: Long, afterPause: Long) {
        every { calculator.calculate(any<Alarm>(), any()) } answers {
            if (secondArg<ZonedDateTime>().toInstant().toEpochMilli() >= pauseEnd) afterPause else duringPause
        }
    }

    @Test
    fun pausingAnArmedAlarmMovesItsArmToTheFirstRingAfterThePause() = runTest {
        val now = System.currentTimeMillis()
        val pauseEnd = now + 2 * 86_400_000L
        val duringPause = now + 15 * 60_000L
        val afterPause = pauseEnd + 7 * 3_600_000L
        ringsAroundPause(pauseEnd, duringPause, afterPause)
        val alarm = enabledAlarm(id = 46L)
        scheduler.schedule(alarm, requestWidgetUpdate = false)

        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings(pauseUntilMillis = pauseEnd)
        scheduler.schedule(alarm, requestWidgetUpdate = false)

        // Nothing runs when the pause is up, so the alarm has to be armed
        // for its comeback already. A disarmed one stayed silent.
        val armed = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertEquals(1, armed.size)
        assertEquals(afterPause, armed.single().triggerAtMs)
        coVerify { repository.updateNextTrigger(46L, afterPause) }
        coVerify(exactly = 0) { repository.updateNextTrigger(46L, 0L) }
    }

    @Test
    fun aQuickTimeInsideThePauseWaitsForTheFirstRingAfterIt() = runTest {
        val now = System.currentTimeMillis()
        val pauseEnd = now + 86_400_000L
        val afterPause = pauseEnd + 3_600_000L
        ringsAroundPause(pauseEnd, duringPause = now + 20 * 60_000L, afterPause = afterPause)
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings(pauseUntilMillis = pauseEnd)

        val armedAsAsked = scheduler.scheduleAt(enabledAlarm(id = 49L), now + 20 * 60_000L, requestWidgetUpdate = false)

        assertEquals(false, armedAsAsked)
        val armed = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertEquals(afterPause, armed.single().triggerAtMs)
        coVerify { repository.updateNextTrigger(49L, afterPause) }
    }

    @Test
    fun aTimeAfterThePauseIsArmedAsAsked() = runTest {
        val now = System.currentTimeMillis()
        val pauseEnd = now + 86_400_000L
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings(pauseUntilMillis = pauseEnd)

        val armedAsAsked = scheduler.scheduleAt(enabledAlarm(id = 50L), pauseEnd + 60_000L, requestWidgetUpdate = false)

        assertEquals(true, armedAsAsked)
        assertEquals(
            pauseEnd + 60_000L,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.single().triggerAtMs
        )
    }

    @Test
    fun aPauseOverAnAlarmThatWasNeverArmedLogsNothing() = runTest {
        val pauseEnd = System.currentTimeMillis() + 86_400_000L
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings(pauseUntilMillis = pauseEnd)
        every { calculator.calculate(any<Alarm>(), any()) } returns pauseEnd + 3_600_000L

        scheduler.schedule(enabledAlarm(id = 47L), requestWidgetUpdate = false)

        verify(exactly = 0) {
            incidentRepository.recordAsync(
                alarmId = 47L,
                fireId = any(),
                scheduledAt = any(),
                eventAt = any(),
                type = any(),
                status = any(),
                reasonCode = AlarmIncidentEvent.REASON_CANCELLED,
                source = any()
            )
        }
    }

    /** A daily alarm whose rings fall on [anchor] plus or minus whole days. */
    private fun ringsDailyThrough(anchor: Long) {
        every { calculator.calculate(any<Alarm>(), any()) } answers {
            val from = secondArg<ZonedDateTime>().toInstant().toEpochMilli()
            // The first ring strictly after [from], like the real calculator.
            anchor + Math.floorDiv(from - anchor, DAY_MS) * DAY_MS + DAY_MS
        }
    }

    @Test
    fun anAlarmPausedUntilADateRingsAtTheResumeInstant() = runTest {
        // Midnight alarms ring on the stroke of the day the pause ends.
        val resumeAt = System.currentTimeMillis() + 3 * DAY_MS
        ringsDailyThrough(resumeAt)
        val paused = enabledAlarm(id = 71L).copy(pausedUntilMillis = resumeAt)

        scheduler.schedule(paused, requestWidgetUpdate = false)

        val armed = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertEquals(resumeAt, armed.single().triggerAtMs)
        coVerify { repository.updateNextTrigger(71L, resumeAt) }
    }

    @Test
    fun anAlarmPausedUntilADateSkipsARingAMinuteBeforeIt() = runTest {
        val resumeAt = System.currentTimeMillis() + 3 * DAY_MS
        ringsDailyThrough(resumeAt - 60_000L)
        val paused = enabledAlarm(id = 72L).copy(pausedUntilMillis = resumeAt)

        scheduler.schedule(paused, requestWidgetUpdate = false)

        val firstRing = resumeAt - 60_000L + DAY_MS
        assertEquals(
            firstRing,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.single().triggerAtMs
        )
        coVerify(exactly = 0) { repository.updateNextTrigger(72L, 0L) }
    }

    @Test
    fun aRebootInsideAnAlarmsOwnPauseArmsItsFirstRingAfterThePause() = runTest {
        // A reboot keeps a stored future trigger. One left inside the pause
        // gives way to the first ring after it, and the stored one is kept.
        val now = System.currentTimeMillis()
        val resumeAt = now + 2 * DAY_MS
        ringsDailyThrough(resumeAt + 7 * 3_600_000L)
        val insidePause = enabledAlarm(id = 73L).copy(pausedUntilMillis = resumeAt, nextTriggerTime = now + 3_600_000L)
        val afterPause = enabledAlarm(id = 74L).copy(pausedUntilMillis = resumeAt, nextTriggerTime = resumeAt + 7 * 3_600_000L)
        coEvery { repository.getEnabled() } returns listOf(insidePause, afterPause)

        scheduler.rescheduleAllInBatches(forceRecalculate = false)

        val firstRing = resumeAt + 7 * 3_600_000L
        coVerify { repository.updateNextTrigger(73L, firstRing) }
        coVerify { repository.updateNextTrigger(74L, firstRing) }
        coVerify(exactly = 0) { repository.updateNextTrigger(73L, now + 3_600_000L) }
        val armed = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertEquals(listOf(firstRing, firstRing), armed.map { it.triggerAtMs })
    }

    @Test
    fun aPauseThatHasRunOutHoldsNothing() = runTest {
        val now = System.currentTimeMillis()
        ringsDailyThrough(now + 3_600_000L)
        val unpaused = enabledAlarm(id = 75L).copy(pausedUntilMillis = now - 60_000L)

        scheduler.schedule(unpaused, requestWidgetUpdate = false)

        assertEquals(
            now + 3_600_000L,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.single().triggerAtMs
        )
    }

    @Test
    fun handleAlarmFiredTearsDownStaleExactAlarmForOneShot() = runTest {
        // A smart-wake early fire starts AlarmService directly without consuming
        // the original exact-alarm PendingIntent, so handleAlarmFired() must cancel
        // it for a one-shot — otherwise the alarm fires a second time at the
        // originally-scheduled minute.
        val triggerTime = System.currentTimeMillis() + 20 * 60_000L
        val oneShot = enabledAlarm(id = 55L).copy(repeatDays = emptySet())
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        coEvery { repository.getById(55L) } returns oneShot

        scheduler.schedule(oneShot, requestWidgetUpdate = false)
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarmManager.scheduledAlarms.size)

        scheduler.handleAlarmFired(55L)

        assertEquals(0, alarmManager.scheduledAlarms.size)
        coVerify { repository.setEnabled(55L, false, 0L) }
    }

    @Test
    fun handleAlarmFiredLeavesAOneShotAlreadyMovedPastTheRingThatEnded() = runTest {
        // The calendar auto-alarm keeps the wake-up check when it moves the row
        // on to the next meeting. Ending that check's re-fire of the old ring
        // mustn't switch off or disarm the new time.
        val endedRing = System.currentTimeMillis() - 30 * 60_000L
        val nextArm = System.currentTimeMillis() + 20 * 3_600_000L
        val moved = enabledAlarm(id = 57L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = nextArm,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns nextArm
        coEvery { repository.getById(57L) } returns moved
        scheduler.schedule(moved, requestWidgetUpdate = false)
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarmManager.scheduledAlarms.size)

        scheduler.handleAlarmFired(57L, firedScheduledAt = endedRing, wakeCheckRefire = true)

        assertEquals(1, alarmManager.scheduledAlarms.size)
        coVerify(exactly = 0) { repository.setEnabled(57L, any(), any()) }
    }

    @Test
    fun handleAlarmFiredKnowsAnOccurrenceThatEndedBeforeWithoutTheWakeCheckFlag() = runTest {
        // The wake-up check's re-fire came up through the full-screen fallback,
        // so a fresh service ended it and never saw the flag.
        val endedRing = System.currentTimeMillis() - 30 * 60_000L
        val nextArm = System.currentTimeMillis() + 20 * 3_600_000L
        val calendarRow = enabledAlarm(id = 61L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = endedRing,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        coEvery { repository.getById(61L) } returns calendarRow
        scheduler.handleAlarmFired(61L, firedScheduledAt = endedRing)
        coVerify(exactly = 1) { repository.setEnabled(61L, false, 0L) }

        val moved = calendarRow.copy(nextTriggerTime = nextArm)
        every { calculator.calculate(any<Alarm>(), any()) } returns nextArm
        coEvery { repository.getById(61L) } returns moved
        scheduler.schedule(moved, requestWidgetUpdate = false)
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarmManager.scheduledAlarms.size)

        scheduler.handleAlarmFired(61L, firedScheduledAt = endedRing)

        assertEquals(1, alarmManager.scheduledAlarms.size)
        coVerify(exactly = 1) { repository.setEnabled(61L, any(), any()) }
    }

    @Test
    fun snoozingAReRingOfAMovedCalendarRowPutsTheNextMeetingBackWhenTheSnoozeEnds() = runTest {
        // The row moved on to tomorrow's meeting, the wake-up check rang
        // today's ended ring again, and it was snoozed. The snooze takes the
        // row's arm. Ending it used to switch the row off and leave the next
        // meeting without an alarm until a calendar pass ran.
        val endedRing = System.currentTimeMillis() - 30 * 60_000L
        val nextArm = System.currentTimeMillis() + 20 * 3_600_000L
        val moved = enabledAlarm(id = 64L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = nextArm,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns nextArm
        coEvery { repository.getById(64L) } returns moved
        scheduler.schedule(moved, requestWidgetUpdate = false)

        scheduler.holdNextArmForSnooze(moved, endedRing, wakeCheckRefire = true)
        val snoozeEnd = System.currentTimeMillis() + 10 * 60_000L
        assertTrue(scheduler.scheduleSnoozeAt(moved, snoozeEnd))
        coEvery { repository.getById(64L) } returns moved.copy(nextTriggerTime = snoozeEnd)

        // The snooze rings and is dismissed: the service clears its state, then ends the ring.
        AlarmRuntimeState.clear(context, 64L)
        scheduler.handleAlarmFired(64L, firedScheduledAt = snoozeEnd)

        coVerify(exactly = 0) { repository.setEnabled(64L, false, any()) }
        coVerifyOrder {
            repository.updateNextTrigger(64L, snoozeEnd)
            repository.updateNextTrigger(64L, nextArm)
        }
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarmManager.scheduledAlarms.size)
        assertEquals(0L, AlarmRuntimeState.takeResumeAt(context, 64L))
    }

    @Test
    fun snoozingACalendarRowsOwnRingStillEndsTheRow() = runTest {
        // Its own ring, not an ended one ringing again: nothing is held, and
        // ending the snooze switches the one-shot off as before.
        val ringAt = System.currentTimeMillis() - 2 * 60_000L
        val calendarRow = enabledAlarm(id = 65L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = ringAt,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns ringAt
        coEvery { repository.getById(65L) } returns calendarRow

        scheduler.holdNextArmForSnooze(calendarRow, ringAt, wakeCheckRefire = false)
        val snoozeEnd = System.currentTimeMillis() + 10 * 60_000L
        assertTrue(scheduler.scheduleSnoozeAt(calendarRow, snoozeEnd))
        coEvery { repository.getById(65L) } returns calendarRow.copy(nextTriggerTime = snoozeEnd)
        AlarmRuntimeState.clear(context, 65L)
        scheduler.handleAlarmFired(65L, firedScheduledAt = snoozeEnd)

        coVerify(exactly = 1) { repository.setEnabled(65L, false, 0L) }
    }

    @Test
    fun aHeldNextMeetingAlreadyInThePastIsNotPutBack() = runTest {
        val ringAt = System.currentTimeMillis() - 2 * 60_000L
        val calendarRow = enabledAlarm(id = 66L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = ringAt,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        coEvery { repository.getById(66L) } returns calendarRow
        AlarmRuntimeState.setResumeAt(context, 66L, System.currentTimeMillis() - 60_000L)

        scheduler.handleAlarmFired(66L, firedScheduledAt = ringAt)

        coVerify(exactly = 1) { repository.setEnabled(66L, false, 0L) }
        assertEquals(0L, AlarmRuntimeState.takeResumeAt(context, 66L))
    }

    @Test
    fun handleAlarmFiredKeepsTheEndedMarkWhenTheBedtimeSyncFails() = runTest {
        // The row is already off by the time the Bedtime rule is synced, so a
        // failure there mustn't lose the mark for that ring.
        val ringAt = System.currentTimeMillis() - 2 * 60_000L
        val calendarRow = enabledAlarm(id = 62L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = ringAt,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        coEvery { repository.getById(62L) } returns calendarRow
        coEvery { preferencesManager.getCurrentSettings() } throws IllegalStateException("settings")

        runCatching { scheduler.handleAlarmFired(62L, firedScheduledAt = ringAt) }

        coVerify(exactly = 1) { repository.setEnabled(62L, false, 0L) }
        assertEquals(ringAt, AlarmRuntimeState.lastEndedOccurrence(context, 62L))
    }

    @Test
    fun handleAlarmFiredSavesTheEndedMarkOnlyOnceTheRowIsUpdated() = runTest {
        // The mark is saved after the row update. A ring handled twice because
        // the first pass never finished is still that ring's first ending.
        val ringAt = System.currentTimeMillis() - 2 * 60_000L
        val calendarRow = enabledAlarm(id = 63L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = ringAt,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        coEvery { repository.getById(63L) } returns calendarRow
        coEvery { repository.setEnabled(63L, false, 0L) } throws IllegalStateException("killed")

        runCatching { scheduler.handleAlarmFired(63L, firedScheduledAt = ringAt) }

        assertEquals(0L, AlarmRuntimeState.lastEndedOccurrence(context, 63L))
    }

    @Test
    fun handleAlarmFiredEndsACalendarAlarmAZoneChangeMovedPastItsOwnRing() = runTest {
        // A move west while the calendar alarm rings recalculates today's 8:00
        // three hours later. That ring is the row's own, not the wake-up check
        // ringing an old one again, so ending it still switches the row off.
        val ringAt = System.currentTimeMillis() - 2 * 60_000L
        val shifted = ringAt + 3 * 3_600_000L
        val rolled = enabledAlarm(id = 60L).copy(
            repeatDays = emptySet(),
            nextTriggerTime = shifted,
            profileName = CalendarAutoAlarmWorker.AUTO_PROFILE
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns shifted
        coEvery { repository.getById(60L) } returns rolled
        scheduler.schedule(rolled, requestWidgetUpdate = false)
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarmManager.scheduledAlarms.size)

        scheduler.handleAlarmFired(60L, firedScheduledAt = ringAt)

        assertEquals(0, alarmManager.scheduledAlarms.size)
        coVerify { repository.setEnabled(60L, false, 0L) }
    }

    @Test
    fun handleAlarmFiredEndsAOneShotThatRangEarlyForItsOwnTime() = runTest {
        // A smart-wake ring carries the row's own time, so it still ends the row.
        val triggerTime = System.currentTimeMillis() + 20 * 60_000L
        val oneShot = enabledAlarm(id = 58L).copy(repeatDays = emptySet(), nextTriggerTime = triggerTime)
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        coEvery { repository.getById(58L) } returns oneShot
        scheduler.schedule(oneShot, requestWidgetUpdate = false)
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))

        scheduler.handleAlarmFired(58L, firedScheduledAt = triggerTime)

        assertEquals(0, alarmManager.scheduledAlarms.size)
        coVerify { repository.setEnabled(58L, false, 0L) }
    }

    @Test
    fun handleAlarmFiredEndsAOneShotThatAReschedulePassRolledToTomorrowMidRing() = runTest {
        // A time or zone change while a plain one-shot rings recalculates it
        // to tomorrow. Dismissing that ring still has to switch it off.
        val ringAt = System.currentTimeMillis() - 2 * 60_000L
        val tomorrow = ringAt + 24 * 3_600_000L
        val ringing = enabledAlarm(id = 59L).copy(repeatDays = emptySet(), nextTriggerTime = ringAt)
        every { calculator.calculate(any<Alarm>(), any()) } returns tomorrow
        coEvery { repository.getEnabled() } returns listOf(ringing)
        scheduler.rescheduleAllInBatches(forceRecalculate = false)
        coVerify { repository.updateNextTrigger(59L, tomorrow) }
        coEvery { repository.getById(59L) } returns ringing.copy(nextTriggerTime = tomorrow)
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(1, alarmManager.scheduledAlarms.size)

        scheduler.handleAlarmFired(59L, firedScheduledAt = ringAt)

        assertEquals(0, alarmManager.scheduledAlarms.size)
        coVerify { repository.setEnabled(59L, false, 0L) }
    }

    @Test
    fun handleAlarmFiredRecurringAfterEarlyFireSkipsTheOriginalMinute() = runTest {
        // Smart-wake fires a recurring alarm early; the user dismisses before
        // the original minute. The reschedule must floor "next" past the
        // original occurrence or the alarm rings a second time at it.
        val originalTrigger = System.currentTimeMillis() + 10 * 60_000L
        val nextDay = originalTrigger + 24 * 3_600_000L
        val recurring = enabledAlarm(id = 66L)
        coEvery { repository.getById(66L) } returns recurring
        val fromSlot = slot<java.time.ZonedDateTime>()
        every { calculator.calculate(any<Alarm>(), capture(fromSlot)) } returns nextDay

        scheduler.handleAlarmFired(66L, firedScheduledAt = originalTrigger)

        assertTrue(fromSlot.captured.toInstant().toEpochMilli() >= originalTrigger + 60_000L)
        coVerify { repository.updateNextTrigger(66L, nextDay) }
    }

    @Test
    fun oneShotHolidaySuppressionStoresZeroTrigger() = runTest {
        // Storing the suppressed future trigger let reboot/app-update
        // reschedules re-arm the alarm without a holiday check, so it fired
        // on the holiday the user asked to skip.
        val triggerTime = System.currentTimeMillis() + 20 * 60_000L
        val oneShot = enabledAlarm(id = 88L).copy(repeatDays = emptySet(), skipOnHolidays = true)
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        coEvery { preferencesManager.getCurrentSettings() } returns
            AppSettings(holidayAutoSkipEnabled = true)
        coEvery { holidayRepository.isHoliday(any()) } returns true

        scheduler.schedule(oneShot, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(88L, 0L) }
        assertEquals(
            0,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.size
        )
    }

    @Test
    fun forceRecalculatePreservesLiveSnoozeTrigger() = runTest {
        // Automatic forced reschedules (dashboard location/solar refresh,
        // TIME_SET) must not silently un-snooze: a stored trigger earlier
        // than the natural next occurrence is a live snooze.
        val now = System.currentTimeMillis()
        val snoozeAt = now + 5 * 60_000L
        val naturalNext = now + 20 * 3_600_000L
        val alarm = enabledAlarm(id = 9L).copy(nextTriggerTime = snoozeAt)
        coEvery { repository.getEnabled() } returns listOf(alarm)
        every { calculator.calculate(any<Alarm>(), any()) } returns naturalNext

        scheduler.rescheduleAllInBatches(forceRecalculate = true, batchSize = 5)

        coVerify { repository.updateNextTrigger(9L, snoozeAt) }
    }

    @Test
    fun rescheduleAllKeepsExistingFutureTriggerAndReturnsProcessedCount() = runTest {
        val triggerTime = System.currentTimeMillis() + 30 * 60_000L
        val alarm = enabledAlarm(id = 7L).copy(nextTriggerTime = triggerTime)
        coEvery { repository.getEnabled() } returns listOf(alarm)

        val processed = scheduler.rescheduleAllInBatches(forceRecalculate = false, batchSize = 1)

        assertEquals(1, processed)
        coVerify { repository.updateNextTrigger(7L, triggerTime) }
        verify { WidgetUpdater.requestUpdate(context) }
    }

    @Test
    fun weatherEarlyShiftsTriggerTimeWhenSnowForecast() = runTest {
        val triggerTime = System.currentTimeMillis() + 8 * 3_600_000L
        val triggerDate = java.time.Instant.ofEpochMilli(triggerTime)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        val alarm = enabledAlarm(id = 99L).copy(weatherEarlyMinutes = 15)
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime

        val weatherResponse = com.sysadmindoc.alarmclock.data.remote.WeatherResponse(
            current = null,
            hourly = null,
            daily = com.sysadmindoc.alarmclock.data.remote.DailyWeather(
                time = listOf(triggerDate),
                maxTemp = listOf(28.0),
                minTemp = listOf(20.0),
                weatherCode = listOf(71),
                precipChance = null,
                sunrise = null,
                sunset = null,
                uvIndexMax = null
            ),
            currentUnits = null
        )
        every { weatherRepository.getCachedWeather() } returns weatherResponse

        scheduler.schedule(alarm, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(99L, triggerTime - 15 * 60_000L) }
    }

    @Test
    fun weatherEarlyNoShiftWhenClearForecast() = runTest {
        val triggerTime = System.currentTimeMillis() + 8 * 3_600_000L
        val triggerDate = java.time.Instant.ofEpochMilli(triggerTime)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        val alarm = enabledAlarm(id = 100L).copy(weatherEarlyMinutes = 15)
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime

        val weatherResponse = com.sysadmindoc.alarmclock.data.remote.WeatherResponse(
            current = null,
            hourly = null,
            daily = com.sysadmindoc.alarmclock.data.remote.DailyWeather(
                time = listOf(triggerDate),
                maxTemp = listOf(72.0),
                minTemp = listOf(55.0),
                weatherCode = listOf(0),
                precipChance = null,
                sunrise = null,
                sunset = null,
                uvIndexMax = null
            ),
            currentUnits = null
        )
        every { weatherRepository.getCachedWeather() } returns weatherResponse

        scheduler.schedule(alarm, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(100L, triggerTime) }
    }

    @Test
    fun isSnowOrIceCodeMatchesExpectedWmoCodes() {
        val snowCodes = listOf(56, 57, 66, 67, 71, 73, 75, 77, 85, 86)
        val clearCodes = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 61, 63, 65, 80, 81, 82, 95, 96, 99)
        snowCodes.forEach { assert(AlarmScheduler.isSnowOrIceCode(it)) { "Expected $it to be snow/ice" } }
        clearCodes.forEach { assert(!AlarmScheduler.isSnowOrIceCode(it)) { "Expected $it to NOT be snow/ice" } }
    }

    @Test
    fun oneShotOnACalendarTaggedDayStoresZeroTrigger() = runTest {
        val triggerTime = System.currentTimeMillis() + 20 * 60_000L
        val oneShot = enabledAlarm(id = 88L).copy(
            repeatDays = emptySet(),
            skipCalendarTag = "#holiday"
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        every { calendarRepository.hasReadPermission() } returns true
        every { calendarRepository.getEventsOverlapping(any(), any()) } returns
            Result.success(listOf(timedEvent("Office closed #Holiday", triggerTime)))

        scheduler.schedule(oneShot, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(88L, 0L) }
        assertEquals(
            0,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.size
        )
    }

    @Test
    fun repeatingAlarmMovesPastACalendarTaggedDay() = runTest {
        val now = System.currentTimeMillis()
        val taggedDay = now + 2 * 3_600_000L
        val nextWeek = taggedDay + 7 * 86_400_000L
        val alarm = enabledAlarm(id = 61L).copy(skipCalendarTag = "#holiday")
        every { calculator.calculate(any<Alarm>(), any()) } answers {
            val from = secondArg<ZonedDateTime>().toInstant().toEpochMilli()
            if (from <= now + 60_000L) taggedDay else nextWeek
        }
        every { calendarRepository.hasReadPermission() } returns true
        every { calendarRepository.getEventsOverlapping(any(), any()) } returns
            Result.success(listOf(timedEvent("#holiday", taggedDay)))

        scheduler.schedule(alarm, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(61L, nextWeek) }
    }

    @Test
    fun calendarTagIsIgnoredWithoutCalendarPermission() = runTest {
        val triggerTime = System.currentTimeMillis() + 20 * 60_000L
        val oneShot = enabledAlarm(id = 89L).copy(
            repeatDays = emptySet(),
            skipCalendarTag = "#holiday"
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        every { calendarRepository.hasReadPermission() } returns false

        scheduler.schedule(oneShot, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(89L, triggerTime) }
        verify(exactly = 0) { calendarRepository.getEventsOverlapping(any(), any()) }
    }

    @Test
    fun calendarReadFailureKeepsTheAlarm() = runTest {
        val triggerTime = System.currentTimeMillis() + 20 * 60_000L
        val oneShot = enabledAlarm(id = 90L).copy(
            repeatDays = emptySet(),
            skipCalendarTag = "#holiday"
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        every { calendarRepository.hasReadPermission() } returns true
        every { calendarRepository.getEventsOverlapping(any(), any()) } returns
            Result.failure(SecurityException("revoked"))

        scheduler.schedule(oneShot, requestWidgetUpdate = false)

        coVerify { repository.updateNextTrigger(90L, triggerTime) }
    }

    @Test
    fun calendarRefreshReschedulesTaggedAlarmsAndLeavesASnoozeAlone() = runTest {
        val now = System.currentTimeMillis()
        val natural = now + 20 * 3_600_000L
        val snoozeAt = now + 5 * 60_000L
        val snoozed = enabledAlarm(id = 1L).copy(skipCalendarTag = "gym", nextTriggerTime = snoozeAt)
        val tagged = enabledAlarm(id = 2L).copy(skipCalendarTag = "gym")
        val untagged = enabledAlarm(id = 3L)
        coEvery { repository.getEnabled() } returns listOf(snoozed, tagged, untagged)
        every { calculator.calculate(any<Alarm>(), any()) } returns natural
        every { calendarRepository.hasReadPermission() } returns true
        every { calendarRepository.getEventsOverlapping(any(), any()) } returns
            Result.success(emptyList())

        val processed = scheduler.rescheduleCalendarTaggedAlarms()

        assertEquals(2, processed)
        coVerify { repository.updateNextTrigger(2L, natural) }
        coVerify(exactly = 0) { repository.updateNextTrigger(1L, any()) }
        coVerify(exactly = 0) { repository.updateNextTrigger(3L, any()) }
    }

    @Test
    fun calendarRefreshBringsBackADayWhoseTagWasRemoved() = runTest {
        val now = System.currentTimeMillis()
        val taggedDay = now + 2 * 3_600_000L
        val nextWeek = taggedDay + 7 * 86_400_000L
        val alarm = enabledAlarm(id = 62L).copy(skipCalendarTag = "#holiday")
        every { calculator.calculate(any<Alarm>(), any()) } answers {
            val from = secondArg<ZonedDateTime>().toInstant().toEpochMilli()
            if (from < taggedDay) taggedDay else nextWeek
        }
        every { calendarRepository.hasReadPermission() } returns true
        every { calendarRepository.getEventsOverlapping(any(), any()) } returns
            Result.success(listOf(timedEvent("#holiday", taggedDay)))
        scheduler.schedule(alarm, requestWidgetUpdate = false)
        coVerify { repository.updateNextTrigger(62L, nextWeek) }

        every { calendarRepository.getEventsOverlapping(any(), any()) } returns
            Result.success(emptyList())
        coEvery { repository.getEnabled() } returns listOf(alarm.copy(nextTriggerTime = nextWeek))
        scheduler.rescheduleCalendarTaggedAlarms()

        coVerify { repository.updateNextTrigger(62L, taggedDay) }
    }

    @Test
    fun calendarRefreshNeverUndoesASkipNext() = runTest {
        // The stored trigger sits past the natural one because the user
        // skipped it, not because of the calendar, so a calendar sync must
        // leave it there.
        val now = System.currentTimeMillis()
        val skippedDay = now + 2 * 3_600_000L
        val nextWeek = skippedDay + 7 * 86_400_000L
        val alarm = enabledAlarm(id = 63L).copy(
            skipCalendarTag = "#holiday",
            nextTriggerTime = nextWeek
        )
        every { calculator.calculate(any<Alarm>(), any()) } answers {
            val from = secondArg<ZonedDateTime>().toInstant().toEpochMilli()
            if (from < skippedDay) skippedDay else nextWeek
        }
        every { calendarRepository.hasReadPermission() } returns true
        every { calendarRepository.getEventsOverlapping(any(), any()) } returns
            Result.success(emptyList())
        coEvery { repository.getEnabled() } returns listOf(alarm)

        scheduler.rescheduleCalendarTaggedAlarms()

        coVerify { repository.updateNextTrigger(63L, nextWeek) }
        coVerify(exactly = 0) { repository.updateNextTrigger(63L, skippedDay) }
    }

    @Test
    fun theCachedAlarmMovingLaterPutsTheNextEnabledAlarmInTheDirectBootCache() = runTest {
        // A weekly alarm rings and rolls to next week while a daily one rings
        // tomorrow. The pre-unlock fallback has to cover the daily one.
        val now = System.currentTimeMillis()
        val tomorrow = now + 86_400_000L
        val nextWeek = now + 7 * 86_400_000L
        DirectBootAlarmCache.clear(context)
        DirectBootAlarmCache.saveIfEarlier(context, enabledAlarm(id = 70L), now + 3_600_000L)
        coEvery { repository.getEnabled() } returns listOf(
            enabledAlarm(id = 70L).copy(nextTriggerTime = nextWeek),
            enabledAlarm(id = 71L).copy(nextTriggerTime = tomorrow)
        )
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings(is24HourFormat = true)
        every { calculator.calculate(any<Alarm>(), any()) } returns nextWeek

        scheduler.schedule(enabledAlarm(id = 70L), requestWidgetUpdate = false)

        val cached = DirectBootAlarmCache.read(context)
        assertEquals(71L, cached?.alarmId)
        assertEquals(tomorrow, cached?.triggerTime)
        // The ring before the first unlock can't read Settings, so the time is written out in the app's format.
        assertEquals(AlarmTimeFormatter.format(tomorrow, is24Hour = true), cached?.timeLabel)
    }

    @Test
    fun cancellingTheCachedAlarmRefillsTheDirectBootCache() = runTest {
        val now = System.currentTimeMillis()
        val later = now + 2 * 3_600_000L
        DirectBootAlarmCache.clear(context)
        DirectBootAlarmCache.saveIfEarlier(context, enabledAlarm(id = 72L), now + 3_600_000L)
        coEvery { repository.getEnabled() } returns listOf(
            // The database can still show the cancelled alarm for a moment.
            enabledAlarm(id = 72L).copy(nextTriggerTime = now + 3_600_000L),
            enabledAlarm(id = 73L).copy(nextTriggerTime = later)
        )

        scheduler.cancel(72L)
        scheduler.pendingDirectBootRefill?.join()

        assertEquals(73L, DirectBootAlarmCache.read(context)?.alarmId)
    }

    @Test
    fun endingAOneShotBeforeItsSnoozeRingsDropsTheSnoozeFromTheDirectBootCache() = runTest {
        // A snooze dismissed early ends the one-shot. The cache kept the
        // snooze time, so a reboot before it armed the pre-unlock fallback
        // and the switched-off alarm rang anyway.
        val now = System.currentTimeMillis()
        val snoozeAt = now + 10 * 60_000L
        val tomorrow = now + 86_400_000L
        val snoozed = enabledAlarm(id = 74L).copy(repeatDays = emptySet(), nextTriggerTime = snoozeAt)
        DirectBootAlarmCache.clear(context)
        DirectBootAlarmCache.saveIfEarlier(context, snoozed, snoozeAt)
        assertTrue(DirectBootAlarmCache.scheduleCachedAlarm(context))
        coEvery { repository.getById(74L) } returns snoozed
        coEvery { repository.getEnabled() } returns listOf(
            enabledAlarm(id = 75L).copy(nextTriggerTime = tomorrow)
        )

        scheduler.handleAlarmFired(74L)

        assertFalse(directBootFallbackArmed(74L))
        val cached = DirectBootAlarmCache.read(context)
        assertEquals(75L, cached?.alarmId)
        assertEquals(tomorrow, cached?.triggerTime)
    }

    @Test
    fun theRescheduleAfterUnlockCancelsAFallbackLeftForAnAlarmThatIsOff() = runTest {
        // Locked boot armed the fallback from the cache. The reschedule after
        // unlock re-arms enabled alarms only, so clearing the cache has to
        // take that fallback down with it.
        val snoozeAt = System.currentTimeMillis() + 10 * 60_000L
        val off = enabledAlarm(id = 76L).copy(repeatDays = emptySet(), nextTriggerTime = snoozeAt)
        DirectBootAlarmCache.clear(context)
        DirectBootAlarmCache.saveIfEarlier(context, off, snoozeAt)
        assertTrue(DirectBootAlarmCache.scheduleCachedAlarm(context))
        assertTrue(directBootFallbackArmed(76L))
        coEvery { repository.getEnabled() } returns emptyList()

        scheduler.rescheduleAllInBatches()

        assertFalse(directBootFallbackArmed(76L))
        assertEquals(null, DirectBootAlarmCache.read(context))
    }

    @Test
    fun aFailedArmLeavesNothingThatReadsAsArmed() = runTest {
        every { calculator.calculate(any<Alarm>(), any()) } returns
            System.currentTimeMillis() + 15 * 60_000L

        for ((id, denied) in listOf(50L to false, 52L to true)) {
            val failing = schedulerOver(failingAlarmManager(denied))

            failing.schedule(enabledAlarm(id), requestWidgetUpdate = false)

            assertFalse(failing.isArmed(id))
            verify {
                incidentRepository.recordAsync(
                    alarmId = id,
                    fireId = any(),
                    scheduledAt = any(),
                    eventAt = any(),
                    type = AlarmIncidentEvent.TYPE_SCHEDULE,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = if (denied) {
                        "SET_AND_ALLOW_WHILE_IDLE_FAILED_IllegalStateException"
                    } else {
                        "SET_ALARM_CLOCK_FAILED_IllegalStateException"
                    },
                    source = "AlarmScheduler"
                )
            }
        }
    }

    @Test
    fun failedReArmsKeepTheLiveArmAsItWas() = runTest {
        val first = System.currentTimeMillis() + 15 * 60_000L
        val day = 24 * 3_600_000L

        for ((id, denied, viaScheduleAt) in listOf(
            Triple(51L, false, false),
            Triple(53L, true, false),
            Triple(55L, false, true),
            Triple(57L, true, true)
        )) {
            // The row holds whatever the scheduler last stored, as Room would.
            var stored = 0L
            coEvery { repository.updateNextTrigger(id, any()) } answers { stored = secondArg() }
            coEvery { repository.getById(id) } answers { enabledAlarm(id).copy(nextTriggerTime = stored) }
            val alarmManager = failingAlarmManager(denied, armsThatWork = 1)
            val flaky = schedulerOver(alarmManager)

            for (trigger in listOf(first, first + day, first + 2 * day)) {
                if (viaScheduleAt) {
                    flaky.scheduleAt(enabledAlarm(id), trigger, requestWidgetUpdate = false)
                } else {
                    every { calculator.calculate(any<Alarm>(), any()) } returns trigger
                    flaky.schedule(enabledAlarm(id), requestWidgetUpdate = false)
                }
            }

            // Each failed call got back the PendingIntent AlarmManager still
            // holds from the first and wrote its own time into it. Cancelling
            // it would silence the first arm, and leaving a later time in it
            // would make the first arm ring as that occurrence.
            verify(exactly = 3) { alarmManager.setAlarmClock(any(), any()) }
            assertTrue(flaky.isArmed(id))
            val armed = shadowOf(armedPendingIntent(id)).savedIntent
            assertEquals(first, armed.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, -1L))
            assertEquals(
                AlarmIncidentEvent.fireIdFor(id, first),
                armed.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID)
            )
            assertEquals(first, stored)
        }
    }

    @Test
    fun aFailedReArmKeepsAPastArmOnlyUntilItRings() = runTest {
        val due = System.currentTimeMillis() - 60_000L
        val next = System.currentTimeMillis() + 24 * 3_600_000L
        every { calculator.calculate(any<Alarm>(), any()) } returns next

        for ((id, denied, fired) in listOf(
            Triple(54L, false, true),
            Triple(56L, true, true),
            Triple(58L, false, false),
            Triple(60L, true, false)
        )) {
            var stored = 0L
            coEvery { repository.updateNextTrigger(id, any()) } answers { stored = secondArg() }
            coEvery { repository.getById(id) } answers { enabledAlarm(id).copy(nextTriggerTime = stored) }
            coEvery { incidentRepository.firedCount(id, due) } returns if (fired) 1 else 0
            val flaky = schedulerOver(failingAlarmManager(denied, armsThatWork = 1))
            // An arm whose time has passed. Its PendingIntent stays registered
            // either way: after it rang, or while an inexact delivery runs late.
            flaky.scheduleAt(enabledAlarm(id), due, requestWidgetUpdate = false)
            assertTrue(flaky.isArmed(id))

            flaky.schedule(enabledAlarm(id), requestWidgetUpdate = false)

            if (fired) {
                assertFalse(flaky.isArmed(id))
                assertEquals(next, stored)
            } else {
                assertTrue(flaky.isArmed(id))
                val armed = shadowOf(armedPendingIntent(id)).savedIntent
                assertEquals(due, armed.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, -1L))
                assertEquals(due, stored)
            }
        }
    }

    @Test
    fun aFailedReArmAfterAnEditorSaveKeepsTheArmAsUnknown() = runTest {
        val first = System.currentTimeMillis() + 15 * 60_000L
        for ((id, denied) in listOf(62L to false, 64L to true)) {
            var stored = 0L
            coEvery { repository.updateNextTrigger(id, any()) } answers { stored = secondArg() }
            coEvery { repository.getById(id) } answers { enabledAlarm(id).copy(nextTriggerTime = stored) }
            val flaky = schedulerOver(failingAlarmManager(denied, armsThatWork = 1))
            flaky.scheduleAt(enabledAlarm(id), first, requestWidgetUpdate = false)
            stored = 0L // the editor saved the alarm, which writes no time

            flaky.scheduleAt(enabledAlarm(id), first + 60 * 60_000L, requestWidgetUpdate = false)

            assertTrue(flaky.isArmed(id))
            val armed = shadowOf(armedPendingIntent(id)).savedIntent
            assertEquals(0L, armed.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, -1L))
            assertEquals(0L, stored)
        }
    }

    @Test
    fun overlappingArmsForOneAlarmTakeTurns() = runTest {
        val id = 71L
        val day = 24 * 3_600_000L
        val first = System.currentTimeMillis() + 15 * 60_000L
        val refused = first + day
        val edited = first + 2 * day
        var stored = 0L
        val gate = CompletableDeferred<Unit>()
        coEvery { repository.updateNextTrigger(id, any()) } coAnswers {
            if (secondArg<Long>() == refused) gate.await()
            stored = secondArg()
        }
        coEvery { repository.getById(id) } answers { enabledAlarm(id).copy(nextTriggerTime = stored) }
        // AlarmManager takes every time but the refused one and holds the last it took.
        var held = 0L
        val alarmManager = mockk<AlarmManager>(relaxed = true)
        every { alarmManager.setAlarmClock(any(), any()) } answers {
            val at = firstArg<AlarmManager.AlarmClockInfo>().triggerTime
            if (at == refused) throw IllegalStateException("policy clamp")
            held = at
        }
        every { alarmManager.setAndAllowWhileIdle(any(), any(), any<PendingIntent>()) } throws
            IllegalStateException("fallback refused")
        val flaky = schedulerOver(alarmManager)
        flaky.scheduleAt(enabledAlarm(id), first, requestWidgetUpdate = false)

        // The refused call reads the live arm, then stalls on its store while
        // an editor save arms a new time. Running on afterwards, it would put
        // the time it read back onto the editor's arm.
        val stalled = launch { flaky.scheduleAt(enabledAlarm(id), refused, requestWidgetUpdate = false) }
        val editor = launch { flaky.scheduleAt(enabledAlarm(id), edited, requestWidgetUpdate = false) }
        runCurrent()
        gate.complete(Unit)
        joinAll(stalled, editor)

        assertEquals(edited, held)
        val armed = shadowOf(armedPendingIntent(id)).savedIntent
        assertEquals(edited, armed.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, -1L))
        assertEquals(edited, stored)
    }

    @Test
    fun aFailedReArmLeavesTheLeadInOnTheKeptRing() = runTest {
        val id = 73L
        val first = System.currentTimeMillis() + 2 * 3_600_000L
        val attempted = first + 24 * 3_600_000L
        var stored = 0L
        coEvery { repository.updateNextTrigger(id, any()) } answers { stored = secondArg() }
        coEvery { repository.getById(id) } answers { enabledAlarm(id).copy(nextTriggerTime = stored) }
        val watchdogs = mutableListOf<OneTimeWorkRequest>()
        every {
            workManager.enqueueUniqueWork(
                FireWatchdogWorker.uniqueName(id),
                any<ExistingWorkPolicy>(),
                capture(watchdogs)
            )
        } returns mockk(relaxed = true)
        val alarmManager = failingAlarmManager(denied = false, armsThatWork = 1)
        val flaky = schedulerOver(alarmManager)
        val alarm = enabledAlarm(id).copy(
            smartAlarmEnabled = true,
            smartAlarmWindowMinutes = 30,
            hueEnabled = true,
            huePreWakeMinutes = 20
        )

        flaky.scheduleAt(alarm, first, requestWidgetUpdate = false)
        flaky.scheduleAt(alarm, attempted, requestWidgetUpdate = false)

        assertEquals(first, stored)
        // AlarmManager still rings at the first time, so the smart window,
        // the sunrise and the Direct Boot copy stay with it.
        for (lead in listOf(30, 20)) {
            verify(exactly = 2) {
                alarmManager.setExactAndAllowWhileIdle(any(), first - lead * 60_000L, any<PendingIntent>())
            }
            verify(exactly = 0) {
                alarmManager.setExactAndAllowWhileIdle(any(), attempted - lead * 60_000L, any<PendingIntent>())
            }
        }
        assertEquals(first, DirectBootAlarmCache.read(context)?.triggerTime)
        // The watchdog covers the time that couldn't be armed.
        assertEquals(
            attempted,
            watchdogs.last().workSpec.input.getLong(FireWatchdogWorker.KEY_SCHEDULED_AT, -1L)
        )
    }

    /**
     * Lets the first [armsThatWork] arms through, then setAlarmClock throws.
     * A policy clamp lands in the generic catch. A denial goes to the inexact
     * fallback, which throws as well.
     */
    private fun failingAlarmManager(denied: Boolean, armsThatWork: Int = 0): AlarmManager {
        val alarmManager = mockk<AlarmManager>(relaxed = true)
        var calls = 0
        every { alarmManager.setAlarmClock(any(), any()) } answers {
            if (++calls > armsThatWork) {
                throw if (denied) SecurityException("exact alarms denied") else IllegalStateException("policy clamp")
            }
        }
        every { alarmManager.setAndAllowWhileIdle(any(), any(), any<PendingIntent>()) } throws
            IllegalStateException("fallback refused")
        return alarmManager
    }

    private fun armedPendingIntent(alarmId: Long): PendingIntent = requireNotNull(
        PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            Intent(context, AlarmReceiver::class.java).setAction("com.sysadmindoc.alarmclock.ALARM_FIRE"),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
    )

    private fun directBootFallbackArmed(alarmId: Long): Boolean =
        DirectBootAlarmReceiver.pendingIntent(
            context = context.applicationContext.createDeviceProtectedStorageContext(),
            snapshot = DirectBootAlarmSnapshot(
                alarmId = alarmId,
                triggerTime = 1L,
                label = "",
                timeLabel = "",
                playDefaultSound = true,
                vibrationEnabled = true,
                updatedAt = 0L
            ),
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) != null

    private fun schedulerOver(alarmManager: AlarmManager) = AlarmScheduler(
        context = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.ALARM_SERVICE) alarmManager else super.getSystemService(name)
        },
        repository = repository,
        calculator = calculator,
        preferencesManager = preferencesManager,
        holidayRepository = holidayRepository,
        alarmIncidentRepository = incidentRepository,
        weatherRepository = weatherRepository,
        calendarRepository = calendarRepository
    )

    private fun timedEvent(title: String, around: Long) = CalendarEvent(
        id = 1L,
        title = title,
        startTime = around - 30 * 60_000L,
        endTime = around + 30 * 60_000L,
        allDay = false,
        location = "",
        calendarColor = 0
    )

    @Test
    fun scheduleMonthlyAlarmArmsBothRemindersAndCancelTakesThemDown() = runTest {
        val triggerTime = System.currentTimeMillis() + 10 * 24 * 3_600_000L
        val alarm = enabledAlarm(id = 66L).copy(
            repeatDays = emptySet(),
            monthlyDay = 15,
            monthlyNoticeDays = 5,
            monthlyHeadsUpDays = 2
        )
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime
        val alarmManager = shadowOf(context.getSystemService(AlarmManager::class.java))

        scheduler.schedule(alarm, requestWidgetUpdate = false)

        val reminderTimes = alarmManager.scheduledAlarms
            .filter { it.alarmClockInfo == null }
            .map { it.triggerAtMs }
            .sorted()
        val zone = java.time.ZoneId.systemDefault()
        val due = java.time.Instant.ofEpochMilli(triggerTime).atZone(zone)
        assertEquals(
            listOf(
                due.minusDays(5).toInstant().toEpochMilli(),
                due.minusDays(2).toInstant().toEpochMilli()
            ),
            reminderTimes
        )

        scheduler.cancel(66L)

        assertTrue(alarmManager.scheduledAlarms.isEmpty())
    }

    @Test
    fun weeklyAlarmGetsNoMonthlyReminders() = runTest {
        val triggerTime = System.currentTimeMillis() + 10 * 24 * 3_600_000L
        val alarm = enabledAlarm(id = 67L).copy(monthlyNoticeDays = 5, monthlyHeadsUpDays = 2)
        every { calculator.calculate(any<Alarm>(), any()) } returns triggerTime

        scheduler.schedule(alarm, requestWidgetUpdate = false)

        assertEquals(
            1,
            shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.size
        )
    }

    private fun enabledAlarm(id: Long): Alarm = Alarm(
        id = id,
        hour = 7,
        minute = 30,
        label = "Morning",
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY)
    )

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}
