package com.sysadmindoc.alarmclock.ui.stats

import android.app.Application
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepSummary
import com.sysadmindoc.alarmclock.data.local.AlarmDatabase
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class ClearHistoryUndoTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val database = Room.inMemoryDatabaseBuilder(context, AlarmDatabase::class.java)
        .allowMainThreadQueries().build()
    private val dao = database.alarmEventDao()

    @After
    fun tearDown() = database.close()

    @Test
    fun `Clear history acts at once and Undo puts every row back as it was`() {
        val rows = runBlocking {
            // Ids with a gap, as after a deleted event, and more than the screen lists.
            (1L..60L).filter { it != 7L }.forEach { id ->
                dao.insert(
                    AlarmEvent(
                        id = id, alarmId = id % 4, alarmLabel = "Alarm $id", scheduledTime = id * 86_400_000L,
                        firedAt = id * 86_400_000L + 20L, action = AlarmEvent.ACTION_DISMISSED,
                        actionAt = id * 86_400_000L + 9_000L, challengeType = "MATH_EASY",
                        challengeSolveTimeMs = 4_000L, challengeRetryCount = 1, snoozeCount = 2, dayOfWeek = 3
                    )
                )
            }
            dao.getAll()
        }
        assertEquals(59, rows.size)
        composeRule.setContent { AlarmClockXtremeTheme { StatsScreen(viewModel = viewModel()) } }
        val clear = context.getString(R.string.settings_clear_history)
        composeRule.waitUntil(10_000L) {
            runCatching {
                composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(clear))
            }.isSuccess
        }

        composeRule.onNodeWithText(clear).performScrollTo().assertWidthIsAtLeast(80.dp).performClick()
        composeRule.waitUntil(5_000L) { runBlocking { dao.count() } == 0 }
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.waitUntil(5_000L) { shown(R.string.stats_history_cleared) }

        composeRule.onNodeWithText(context.getString(R.string.common_undo)).performClick()
        composeRule.waitUntil(5_000L) { runBlocking { dao.count() } == rows.size }
        assertEquals(rows, runBlocking { dao.getAll() })
    }

    @Test
    fun `an alarm that rang before Undo keeps its row beside the restored ones`() = runBlocking {
        val event = AlarmEvent(alarmId = 1, scheduledTime = 10, firedAt = 10, action = AlarmEvent.ACTION_DISMISSED)
        repeat(3) { dao.insert(event) }
        val cleared = dao.takeAll()
        val since = dao.insert(event.copy(alarmId = 2))

        dao.insertAll(cleared)

        assertTrue(cleared.none { it.id == since })
        assertEquals(cleared + event.copy(id = since, alarmId = 2), dao.getAll().sortedBy { it.id })
    }

    private fun shown(text: Int) =
        composeRule.onAllNodes(hasText(context.getString(text))).fetchSemanticsNodes().isNotEmpty()

    private fun viewModel() = StatsViewModel(
        appContext = context,
        eventRepository = AlarmEventRepository(dao),
        actigraphyRepository = mockk(relaxed = true) { every { observeRecent(any()) } returns flowOf(emptyList()) },
        preferencesManager = mockk(relaxed = true) { every { settings } returns flowOf(AppSettings()) },
        healthConnectSleepRepository = mockk(relaxed = true) {
            coEvery { readRecentSleepSummary(any(), any()) } returns HealthConnectSleepSummary()
        }
    )
}
