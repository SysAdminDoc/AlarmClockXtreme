package com.sysadmindoc.alarmclock.ui.alarmlist

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import io.mockk.every
import io.mockk.mockk
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every snackbar the alarm list shows after an action came from an English
 * literal handed to emitFeedback.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class AlarmListFeedbackLocaleTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        every { preferencesManager.getCachedSettings() } returns AppSettings()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `duplicate feedback reads in Japanese`() = runTest(dispatcher) {
        val viewModel = AlarmListViewModel(
            context = context,
            repository = mockk<AlarmRepository>(relaxed = true),
            scheduler = mockk<AlarmScheduler>(relaxed = true),
            calculator = mockk<NextAlarmCalculator>(relaxed = true),
            preferencesManager = preferencesManager,
            eventRepository = mockk<AlarmEventRepository>(relaxed = true)
        )
        val events = mutableListOf<String>()
        // Unconfined so the collector subscribes now and takes the event the
        // moment it is emitted; the flow has no replay.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.feedbackEvents.collect { events += it }
        }

        viewModel.duplicateAlarm(Alarm(id = 5L, hour = 6, minute = 30, label = "ジム"))
        advanceUntilIdle()

        val copyLabel = context.getString(R.string.alarmlist_copy_of, "ジム")
        assertEquals(listOf("「$copyLabel」を複製しました"), events)
    }

    @Test
    fun `bulk counts use the Japanese plural`() {
        assertEquals(
            "3 件のアラームを有効にしました",
            context.resources.getQuantityString(R.plurals.alarmlist_feedback_alarms_enabled, 3, 3)
        )
        assertEquals(
            "1 件のアラームを一時停止しました",
            context.resources.getQuantityString(R.plurals.alarmlist_feedback_alarms_paused, 1, 1)
        )
    }

    @Test
    fun `skip-next feedback reads in Japanese`() {
        val backOn = ZonedDateTime.of(2026, 12, 21, 7, 0, 0, 0, ZoneId.of("UTC"))

        val text = skippedNextFeedback(context, backOn, is24Hour = true)

        assertTrue(text, text.startsWith("次回をスキップしました。再開は "))
        assertTrue(text, text.endsWith(" 7:00 です") || text.endsWith(" 07:00 です"))
    }

    @Test
    fun `search and selection icons are labelled in Japanese`() {
        assertEquals("検索をクリア", context.getString(R.string.alarmlist_clear_search))
        assertEquals("選択を解除", context.getString(R.string.alarmlist_clear_selection))
    }
}
