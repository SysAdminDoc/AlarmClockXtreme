package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The webhook, automation and Home Assistant cards were drawn on top of each other. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingsCardsDoNotOverlapTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `cards in one section sit below each other`() {
        composeRule.setContent {
            LazyColumn {
                settingsItem("services") {
                    AutomationAppsSection(packages = "", onCommit = {})
                    SettingsGroup(title = "Second card", description = "Below the first") {
                        Text("Second body")
                    }
                }
            }
        }

        val first = composeRule.onNodeWithText("App package names", substring = true, useUnmergedTree = true)
            .getUnclippedBoundsInRoot() // the first card's last line
        val second = composeRule.onNodeWithText("Second card", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("second card starts at ${second.top}, first ends after ${first.bottom}", second.top >= first.bottom)
    }
}
