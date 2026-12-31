package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The update check ran once a day at best, and never said what it found or when. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdateCheckNowRowTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var status by mutableStateOf(UpdateCheckUiState.IDLE)
    private var lastChecked by mutableStateOf(0L)
    private var tag by mutableStateOf("")
    private var asked = 0
    private val opened = mutableListOf<String>()

    @Test
    fun `it says what GitHub answered and when`() {
        show()
        composeRule.onNodeWithText("Not checked yet").assertExists()

        composeRule.onNodeWithText("Check now").performClick()
        assertEquals(1, asked)

        status = UpdateCheckUiState.CHECKING
        composeRule.onNodeWithText("Asking GitHub…").assertExists()
        composeRule.onNodeWithText("Check now").assertIsNotEnabled()

        answer("v1.17.0")
        composeRule.onNodeWithText("You have the latest version", substring = true).assertExists()
        composeRule.onNodeWithText("Last checked Dec 31, 3:05 PM", substring = true).assertExists()
        composeRule.onNodeWithText("Open the release page").assertDoesNotExist()
        composeRule.onNodeWithText("Check now").assertIsEnabled()

        answer("v1.18.0")
        composeRule.onNodeWithText("Version 1.18.0 is out", substring = true).assertExists()
        composeRule.onNodeWithText("Open the release page").performClick()
        assertEquals(listOf("https://github.com/SysAdminDoc/AlarmClockXtreme/releases/tag/v1.18.0"), opened)
    }

    @Test
    fun `no answer keeps the time of the last real one`() {
        answer("v1.17.0")
        status = UpdateCheckUiState.NO_ANSWER
        show()
        composeRule.onNodeWithText("GitHub didn’t answer. Try again later.", substring = true).assertExists()
        composeRule.onNodeWithText("Last checked Dec 31, 3:05 PM", substring = true).assertExists()
    }

    private fun answer(latest: String) {
        status = UpdateCheckUiState.IDLE
        tag = latest
        lastChecked = ZonedDateTime.of(2026, 12, 31, 15, 5, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()
        composeRule.waitForIdle()
    }

    private fun show() {
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                AlarmClockXtremeTheme {
                    androidx.compose.foundation.layout.Column {
                        UpdateCheckNowRow(
                            lastCheckedMillis = lastChecked,
                            latestTag = tag,
                            status = status,
                            use24Hour = false,
                            onCheck = { asked++ },
                            installedVersion = "1.17.0"
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }
}
