package com.sysadmindoc.alarmclock.ui.help

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.readiness.AlarmBlockers
import com.sysadmindoc.alarmclock.data.readiness.DoNotDisturb
import com.sysadmindoc.alarmclock.domain.AlarmReason
import com.sysadmindoc.alarmclock.domain.LastAlarm
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.worker.AlarmHealthIssue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class AlarmHelpScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val taps = mutableListOf<String>()
    private val quiet = AlarmBlockers(doNotDisturb = DoNotDisturb.OFF, alarmVolume = 6, alarmVolumeMax = 7)

    @Test
    fun `the last alarm is told in words`() {
        show(
            AlarmHelpState(
                loaded = true,
                lastAlarm = LastAlarm(
                    alarmId = 1L,
                    label = "Work",
                    dueAt = System.currentTimeMillis(),
                    reason = AlarmReason.STOPPED_UNANSWERED,
                    minutes = 10,
                    alsoWrong = listOf(AlarmReason.BACKUP_SOUND)
                ),
                alarmsOn = 1,
                blockers = quiet
            )
        )

        sees(context.resources.getQuantityString(R.plurals.alarm_reason_unanswered_after, 10, 10))
        sees(R.string.alarm_reason_backup_sound)
        sees(R.string.alarm_help_now_clear)
        sees(context.getString(R.string.alarm_help_volume, 6, 7))
    }

    @Test
    fun `everything that would stop the next alarm is listed`() {
        val now = System.currentTimeMillis()
        show(
            AlarmHelpState(
                loaded = true,
                blockers = AlarmBlockers(
                    pausedUntil = now + 86_400_000L,
                    vacationModeOn = true,
                    awayUntil = now + 86_400_000L,
                    doNotDisturb = DoNotDisturb.TOTAL_SILENCE,
                    alarmVolume = 1,
                    alarmVolumeMax = 7
                ),
                phoneIssues = listOf(AlarmHealthIssue(R.string.health_notifications_denied))
            )
        )

        sees(R.string.alarm_help_last_empty)
        sees(R.string.alarm_help_none_on)
        sees("Every alarm is paused until", substring = true)
        sees("Vacation mode is holding your alarms until", substring = true)
        sees(R.string.alarm_help_silenced)
        sees(context.getString(R.string.alarm_help_volume_low, 1, 7))
        sees(R.string.health_notifications_denied)
        composeRule.onNodeWithText(context.getString(R.string.alarm_help_now_clear)).assertDoesNotExist()
    }

    @Test
    fun `the page leads to the checks, the bundle and an issue`() {
        show(AlarmHelpState(loaded = true, alarmsOn = 1, blockers = quiet))

        listOf(R.string.alarm_help_checklist, R.string.alarm_help_share_bundle, R.string.alarm_help_open_issue)
            .forEach { sees(it).assertIsEnabled().performClick() }

        assertEquals(listOf("checklist", "bundle", "issue"), taps)
    }

    @Test
    fun `a bundle being written can't be asked for twice`() {
        show(AlarmHelpState(loaded = true), preparing = true)

        sees(R.string.alarm_help_preparing_bundle).assertIsNotEnabled()
    }

    @Test
    fun `the issue form opens with this phone filled in`() {
        val issue = alarmIssueUri(version = "1.2.3", phone = "Google Pixel 10 & Co", android = "16")

        assertEquals("github.com", issue.host)
        assertEquals("/SysAdminDoc/AlarmClockXtreme/issues/new", issue.path)
        assertEquals("alarm-didnt-ring.yml", issue.getQueryParameter("template"))
        assertEquals("1.2.3", issue.getQueryParameter("version"))
        assertEquals("Google Pixel 10 & Co", issue.getQueryParameter("phone"))
        assertEquals("16", issue.getQueryParameter("android"))
    }

    private fun show(state: AlarmHelpState, preparing: Boolean = false) = composeRule.setContent {
        AlarmClockXtremeTheme {
            AlarmHelpContent(
                state = state,
                preparingBundle = preparing,
                onNavigateBack = {},
                onOpenChecklist = { taps += "checklist" },
                onShareBundle = { taps += "bundle" },
                onOpenIssue = { taps += "issue" }
            )
        }
    }

    private fun sees(text: Int) = sees(context.getString(text))

    private fun sees(text: String, substring: Boolean = false) = run {
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = substring))
        composeRule.onNodeWithText(text, substring = substring).assertExists()
    }
}
