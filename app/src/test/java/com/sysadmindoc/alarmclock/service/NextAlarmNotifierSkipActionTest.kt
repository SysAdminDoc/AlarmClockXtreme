package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.AlarmDatabase
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import java.time.DayOfWeek
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issue #67: the next-alarm notification offered Skip on a snoozed alarm that
 * needs a challenge to stop, and Skip ended it without one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class NextAlarmNotifierSkipActionTest {

    private lateinit var context: Context
    private lateinit var database: AlarmDatabase
    private lateinit var notifier: NextAlarmNotifier
    private var alarmId = 0L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AlarmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        notifier = NextAlarmNotifier(
            context,
            AlarmRepository(database.alarmDao()),
            NextAlarmCalculator(AppSettings()),
            PreferencesManager(context)
        )
    }

    @After
    fun tearDown() {
        notifier.stopObserving()
        AlarmRuntimeState.clear(context, alarmId)
        database.close()
    }

    private fun insert(challenge: String, snoozed: Boolean) {
        alarmId = runBlocking {
            database.alarmDao().insert(
                Alarm(
                    hour = 7,
                    minute = 0,
                    isEnabled = true,
                    repeatDays = setOf(DayOfWeek.MONDAY),
                    challengeType = challenge,
                    nextTriggerTime = System.currentTimeMillis() + 9 * 60_000L
                )
            )
        }
        if (snoozed) AlarmRuntimeState.setSnoozeCount(context, alarmId, 1)
    }

    /** The action titles of the posted next-alarm notification. */
    private fun postedActions(): List<String> {
        val deadline = System.currentTimeMillis() + 5_000L
        while (true) {
            val posted = shadowOf(context.getSystemService(NotificationManager::class.java))
                .getNotification(NextAlarmNotifier.NOTIFICATION_ID_PERSISTENT)
            if (posted != null) return posted.actions.orEmpty().map { it.title.toString() }
            if (System.currentTimeMillis() > deadline) fail("the next-alarm notification never posted")
            Thread.sleep(20)
        }
    }

    private val skip get() = context.getString(R.string.notif_skip_action)

    @Test
    fun `a snoozed alarm that needs a challenge gets no Skip action`() {
        insert(challenge = "MATH_HARD", snoozed = true)

        notifier.startObserving()

        assertEquals(emptyList<String>(), postedActions())
    }

    @Test
    fun `the same alarm keeps Skip before it first rings`() {
        insert(challenge = "MATH_HARD", snoozed = false)

        notifier.startObserving()

        assertTrue(skip in postedActions())
    }

    @Test
    fun `a snoozed alarm without a challenge keeps Skip`() {
        insert(challenge = "NONE", snoozed = true)

        notifier.startObserving()

        assertTrue(skip in postedActions())
    }
}
