package com.sysadmindoc.alarmclock.worker

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.PlaceFix
import com.sysadmindoc.alarmclock.receiver.SkipNextReceiver
import com.sysadmindoc.alarmclock.service.SkipPlaceNotice
import com.sysadmindoc.alarmclock.util.PlaceFixes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import java.time.DayOfWeek
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Anything short of "surely there" has to leave the alarm alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SkipPlaceWorkerTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val incidents = mockk<AlarmIncidentRepository>(relaxed = true)
    private val preferences = mockk<PreferencesManager>()
    private val places = mockk<PlaceFixes>()
    private val ringAt = System.currentTimeMillis() + 3 * 60_000L
    private var alarm = Alarm(
        id = 8L, hour = 7, minute = 0, isEnabled = true, repeatDays = DayOfWeek.entries.toSet(),
        nextTriggerTime = ringAt, skipPlaceEnabled = true, skipPlaceLat = 51.5, skipPlaceLng = -0.125
    )
    private val inside = PlaceFix(51.5, -0.125, accuracyMeters = 25f, ageMillis = 0L)
    private val vague = inside.copy(accuracyMeters = 900f)
    private val elsewhere = inside.copy(latitude = 51.6)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        coEvery { repository.getById(8L) } answers { alarm }
        coEvery { preferences.getCurrentSettings() } returns AppSettings()
        every { places.allowedInBackground() } returns true
        mockkObject(SkipNextReceiver.Companion)
        coEvery { SkipNextReceiver.skip(any(), any()) } returns 5L
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun `a phone that is surely there loses that one ring and says so`() {
        look(flowOf(vague, inside))
        assertSkips(1)
        assertEquals(1, shadowOf(app.getSystemService(NotificationManager::class.java)).size())
        coVerify {
            incidents.record(
                alarmId = 8L,
                fireId = any(),
                scheduledAt = ringAt,
                eventAt = any(),
                type = any(),
                status = any(),
                reasonCode = SkipPlaceWorker.REASON_SKIPPED_AT_PLACE,
                source = any(),
                algorithmVersion = any()
            )
        }
    }

    @Test
    fun `the alarm rings when the phone is elsewhere, can't tell or gets no fix`() {
        look(flowOf(vague, elsewhere, inside))
        look(flowOf(vague, vague))
        look(emptyFlow())
        look(flow { throw SecurityException("the location was taken away") }, expected = null)
        assertSkips(0)
    }

    @Test
    fun `no location in the background leaves the alarm alone`() {
        every { places.allowedInBackground() } returns false
        look(flowOf(inside))
        assertSkips(0)
    }

    @Test
    fun `an alarm changed while the phone was looking keeps its ring`() {
        look(flow {
            alarm = alarm.copy(nextTriggerTime = ringAt + 60_000L)
            emit(inside)
        })
        assertSkips(0)
    }

    @Test
    fun `a ring that couldn't be skipped posts nothing`() {
        coEvery { SkipNextReceiver.skip(any(), any()) } returns null
        look(flowOf(inside))
        assertEquals(0, shadowOf(app.getSystemService(NotificationManager::class.java)).size())
    }

    private fun assertSkips(times: Int) = coVerify(exactly = times) { SkipNextReceiver.skip(any(), 8L) }

    private fun look(fixes: Flow<PlaceFix>, expected: Result? = Result.success()) {
        every { places.fixes() } returns fixes
        val result = runCatching {
            runBlocking {
                TestListenableWorkerBuilder<SkipPlaceWorker>(app)
                    .setInputData(
                        workDataOf(SkipPlaceWorker.KEY_ALARM_ID to 8L, SkipPlaceWorker.KEY_RING_AT to ringAt)
                    )
                    .setWorkerFactory(
                        object : WorkerFactory() {
                            override fun createWorker(
                                appContext: Context,
                                workerClassName: String,
                                workerParameters: WorkerParameters
                            ) = SkipPlaceWorker(
                                appContext, workerParameters, repository, preferences, incidents, places
                            )
                        }
                    )
                    .build()
                    .doWork()
            }
        }.getOrNull()
        assertEquals(expected, result)
    }
}
