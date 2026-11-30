package com.sysadmindoc.alarmclock.service

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.local.AlarmDatabase
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issues #70 and #67: there was no way to turn the persistent next-alarm
 * notification off. Off has to take down what is showing and the wakeup that
 * would bring it back, including one armed before the app restarted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class NextAlarmNotificationOffTest {

    private lateinit var context: Context
    private lateinit var database: AlarmDatabase
    private lateinit var repository: AlarmRepository
    private lateinit var preferences: PreferencesManager
    private val notifiers = mutableListOf<NextAlarmNotifier>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AlarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AlarmRepository(database.alarmDao())
        preferences = PreferencesManager(context)
    }

    @After
    fun tearDown() {
        notifiers.forEach { it.stopObserving() }
        runBlocking {
            preferences.update {
                it.copy(nextAlarmNotificationEnabled = true, nextAlarmNotificationLeadMinutes = 0)
            }
        }
        database.close()
    }

    /** A fresh notifier, the way a new process after a reboot or update starts one. */
    private fun newNotifier() = NextAlarmNotifier(
        context,
        repository,
        NextAlarmCalculator(AppSettings()),
        preferences
    ).also { notifiers += it }

    private fun insertAlarmInTwoHours() = runBlocking {
        database.alarmDao().insert(
            Alarm(
                hour = 6,
                minute = 0,
                isEnabled = true,
                nextTriggerTime = System.currentTimeMillis() + 2 * 60 * 60_000L
            )
        )
    }

    private fun showWakeups() =
        shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.filter { alarm ->
            alarm.operation?.let { shadowOf(it).savedIntent.component?.className } ==
                NextAlarmNotificationReceiver::class.java.name
        }

    private fun posted() =
        shadowOf(context.getSystemService(NotificationManager::class.java))
            .getNotification(NextAlarmNotifier.NOTIFICATION_ID_PERSISTENT) != null

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `turning it off takes the notification down`() {
        insertAlarmInTwoHours()
        newNotifier().startObserving()
        waitFor("the next-alarm notification") { posted() }

        runBlocking { preferences.update { it.copy(nextAlarmNotificationEnabled = false) } }

        waitFor("the notification to go") { !posted() }
    }

    @Test
    fun `a lead wakeup posts nothing while it is off`() {
        insertAlarmInTwoHours()
        runBlocking { preferences.update { it.copy(nextAlarmNotificationEnabled = false) } }

        runBlocking { newNotifier().refreshNow() }
        Thread.sleep(300)

        assertFalse(posted())
    }

    @Test
    fun `off drops a lead wakeup armed before a restart`() {
        insertAlarmInTwoHours()
        runBlocking { preferences.update { it.copy(nextAlarmNotificationLeadMinutes = 10) } }
        val before = newNotifier()
        before.startObserving()
        waitFor("the 10-minute show wakeup") { showWakeups().isNotEmpty() }
        before.stopObserving()

        runBlocking { preferences.update { it.copy(nextAlarmNotificationEnabled = false) } }
        // The new process has no memory of the wakeup the old one armed.
        newNotifier().startObserving()

        waitFor("the leftover show wakeup to go") { showWakeups().isEmpty() }
        assertFalse(posted())
    }
}
