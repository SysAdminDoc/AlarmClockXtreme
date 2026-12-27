package com.sysadmindoc.alarmclock.worker

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.util.AlarmAlertAccess
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.runBlocking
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

/** The daily check missed two switches that keep an alarm's screen away. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlarmHealthWarningTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val notifications = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        // Robolectric has no notification service behind this one and always says no.
        mockkObject(AlarmAlertAccess)
        every { AlarmAlertAccess.canUseFullScreenIntent(any()) } returns true
        AlarmService.createNotificationChannels(context)
    }

    @After
    fun tearDown() = unmockkObject(AlarmAlertAccess)

    @Test
    fun `a blocked or silenced alarm category is reported`() {
        val off = context.getString(R.string.health_alarm_category_off)
        assertFalse(warning(), off in warning())

        listOf(NotificationManager.IMPORTANCE_NONE, NotificationManager.IMPORTANCE_LOW).forEach { importance ->
            notifications.getNotificationChannel(AlarmService.CHANNEL_ALARM).importance = importance
            assertTrue("importance $importance", off in warning())
        }
    }

    @Test
    fun `missing full-screen access is reported`() {
        val off = context.getString(R.string.health_full_screen_off)
        assertFalse(warning(), off in warning())

        every { AlarmAlertAccess.canUseFullScreenIntent(any()) } returns false

        assertTrue(warning(), off in warning())
    }

    @Test
    @Config(sdk = [30])
    fun `notifications switched off before Android 13 don't count as on`() {
        assertTrue(AlarmAlertAccess.notificationsOn(context))

        shadowOf(notifications).setNotificationsEnabled(false)

        assertFalse(AlarmAlertAccess.notificationsOn(context))
        unmockkObject(AlarmAlertAccess)
        assertEquals("nothing to grant there", null, AlarmAlertAccess.canUseFullScreenIntent(context))
    }

    /** What the warning says after a run, or nothing. */
    private fun warning(): String = runBlocking {
        val alarms = mockk<AlarmRepository>()
        coEvery { alarms.getEnabled() } returns listOf(Alarm(id = 1L, hour = 7, minute = 0))
        val worker = TestListenableWorkerBuilder<AlarmHealthWorker>(context)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker = AlarmHealthWorker(appContext, workerParameters, alarms)
            })
            .build()
        worker.doWork()
        shadowOf(notifications).getNotification(AlarmHealthWorker.NOTIFICATION_ID)
            ?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    }
}
