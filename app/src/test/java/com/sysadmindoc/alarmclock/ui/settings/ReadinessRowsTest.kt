package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.preferences.EncryptedSecretKind
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.data.readiness.TestAlarmProof
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings said "7 of 9 ready" and left the reader to guess which two. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h1600dp")
class ReadinessRowsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val fixed = mutableListOf<String>()

    private val ready = SettingsUiState(
        isIgnoringBatteryOptimizations = true,
        canUseFullScreenIntent = true,
        appStandbyBucket = 10,
        testAlarmProof = TestAlarmProof(
            scheduledAt = 1L, firedAt = 2L, completedAt = 3L,
            notificationPermissionGranted = true, fullScreenIntentRequested = true, activityLaunchSucceeded = true
        )
    )

    private val broken = mapOf<ReadinessCheck, SettingsUiState.() -> SettingsUiState>(
        ReadinessCheck.DO_NOT_DISTURB to { copy(alarmMutedByDnd = true) },
        ReadinessCheck.NOTIFICATIONS to { copy(hasNotificationPermission = false) },
        ReadinessCheck.ALARM_CATEGORY to { copy(alarmCategoryOn = false) },
        ReadinessCheck.EXACT_ALARMS to { copy(canScheduleExactAlarms = false) },
        ReadinessCheck.FULL_SCREEN to { copy(canUseFullScreenIntent = false) },
        ReadinessCheck.STATUS_ICON to { copy(settings = settings.copy(showAlarmClockIcon = false)) },
        ReadinessCheck.BATTERY to { copy(isIgnoringBatteryOptimizations = false) },
        ReadinessCheck.STANDBY to { copy(appStandbyBucket = 40) },
        ReadinessCheck.GUARDIAN to {
            copy(
                guardianReadiness = GuardianEscalationPolicy.readiness(
                    canText = true, enabledAlarmCount = 1, hasSendSmsPermission = false, hasCallPhonePermission = true
                )
            )
        },
        ReadinessCheck.TEST_ALARM to { copy(testAlarmProof = TestAlarmProof()) }
    )

    @Test
    fun `every failing check is named with its own fix button`() {
        val everything = broken.values.fold(ready) { state, breakIt -> state.breakIt() }
        show(everything)

        broken.keys.forEach { check ->
            composeRule.onNodeWithText(title(check)).assertExists()
            composeRule.onNode(fixFor(check)).assertExists()
        }
        composeRule.onNodeWithText(context.getString(R.string.settings_ready_count, 0, broken.size)).assertExists()
        assertEquals(ReadinessCheck.DO_NOT_DISTURB, readinessChecks(everything).first { !it.ready }.check)
    }

    @Test
    fun `the count is the list's own, one check at a time`() {
        assertEquals(emptyList<ReadinessResult>(), readinessChecks(ready).filter { !it.ready })
        broken.forEach { (check, breakIt) ->
            assertEquals(listOf(check), readinessChecks(ready.breakIt()).filter { !it.ready }.map { it.check })
        }
        val lostKeys = readinessChecks(ready.copy(undecryptableSecrets = setOf(EncryptedSecretKind.HUE_API_KEY)))
        assertEquals(listOf(ReadinessCheck.SAVED_KEYS), lostKeys.filter { !it.ready }.map { it.check })
    }

    @Test
    fun `with nothing wrong there's no row to read`() {
        show(ready)

        composeRule.onAllNodesWithText(context.getString(R.string.readiness_fix)).assertCountEquals(0)
        composeRule.onNodeWithText(
            context.getString(R.string.settings_ready_count, broken.size - 1, broken.size - 1)
        ).assertExists()
    }

    @Test
    fun `each fix leads to the switch that is off`() {
        show(broken.values.fold(ready) { state, breakIt -> state.breakIt() })

        mapOf(
            ReadinessCheck.DO_NOT_DISTURB to "android.settings.ZEN_MODE_SETTINGS",
            ReadinessCheck.NOTIFICATIONS to Settings.ACTION_APP_NOTIFICATION_SETTINGS,
            ReadinessCheck.ALARM_CATEGORY to Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,
            ReadinessCheck.EXACT_ALARMS to Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            ReadinessCheck.FULL_SCREEN to Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT
        ).forEach { (check, page) ->
            composeRule.onNode(fixFor(check)).performScrollTo().performClick()
            val opened = shadowOf(context).nextStartedActivity
            assertNotNull(check.name, opened)
            assertEquals(page, opened.action)
            if (check == ReadinessCheck.ALARM_CATEGORY) {
                assertEquals(AlarmService.CHANNEL_ALARM, opened.getStringExtra(Settings.EXTRA_CHANNEL_ID))
            }
        }
        composeRule.onNode(fixFor(ReadinessCheck.STATUS_ICON)).performScrollTo().performClick()
        composeRule.onNode(fixFor(ReadinessCheck.BATTERY)).performScrollTo().performClick()
        composeRule.onNode(fixFor(ReadinessCheck.STANDBY)).performScrollTo().performClick()
        composeRule.onNode(fixFor(ReadinessCheck.TEST_ALARM)).performScrollTo().performClick()
        assertEquals(listOf("status icon", "battery", "battery", "test"), fixed)
    }

    private fun title(check: ReadinessCheck): String =
        context.getString(check.problemRes, context.getString(R.string.alarm_notification_channel))

    private fun fixFor(check: ReadinessCheck) = hasClickAction() and hasContentDescription(
        context.getString(
            R.string.readiness_fix_named,
            context.getString(
                if (check == ReadinessCheck.TEST_ALARM) R.string.readiness_run_test else R.string.readiness_fix
            ),
            title(check)
        )
    )

    private fun show(state: SettingsUiState) = composeRule.setContent {
        AlarmClockXtremeTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                WakeReadinessSection(
                    state = state,
                    onOpenOnboardingChecklist = { fixed += "test" },
                    onFixBattery = { fixed += "battery" },
                    onShowStatusIcon = { fixed += "status icon" },
                    onPermissionAnswered = {}
                )
            }
        }
    }
}
