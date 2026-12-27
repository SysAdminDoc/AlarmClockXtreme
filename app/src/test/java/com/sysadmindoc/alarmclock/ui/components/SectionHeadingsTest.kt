package com.sysadmindoc.alarmclock.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.sysadmindoc.alarmclock.ui.settings.SettingsGroup
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Nothing in the app was a heading, so a screen reader had to step through every row. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class SectionHeadingsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `the screen title and each section title are headings, and nothing else is`() {
        composeRule.setContent {
            AlarmClockXtremeTheme {
                Column {
                    AlarmClockHeroHeader(title = "Settings", subtitle = "Everything in one place")
                    SettingsGroup(title = "Snooze") { Text("Snooze length") }
                    SettingsGroup(title = "Vacation") { Text("First day") }
                    AppSectionTitle(title = "Backup", description = "Keep a copy", action = { Text("Now") })
                }
            }
        }

        listOf("Settings", "Snooze", "Vacation", "Backup").forEach { title ->
            composeRule.onNode(hasText(title) and isHeading()).assertExists()
        }
        composeRule.onAllNodes(isHeading()).assertCountEquals(4)
    }
}
