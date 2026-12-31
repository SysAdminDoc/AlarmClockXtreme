package com.sysadmindoc.alarmclock.ui.worldclock

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class RemoveCityUndoTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = context.getSharedPreferences("world_clock_prefs", Context.MODE_PRIVATE)

    @Test
    fun `a city goes at once and Undo puts it back in its place`() {
        val saved = "Europe/London|Asia/Tokyo|America/Sao_Paulo"
        prefs.edit().putString("zones", saved).commit()
        val viewModel = WorldClockViewModel(
            context,
            mockk(relaxed = true) { every { settings } returns flowOf(AppSettings()) }
        )
        composeRule.setContent { AlarmClockXtremeTheme { WorldClockScreen(viewModel) } }

        composeRule.onNodeWithContentDescription(context.getString(R.string.world_remove_city_action, "Tokyo"))
            .performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("Europe/London|America/Sao_Paulo", prefs.getString("zones", null))
        assertEquals(listOf("Europe/London", "America/Sao_Paulo"), viewModel.uiState.value.clocks.map { it.zoneId })
        composeRule.onNode(isDialog()).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.world_city_removed, "Tokyo")).assertExists()

        composeRule.onNodeWithText(context.getString(R.string.common_undo)).performClick()
        composeRule.waitUntil(5_000L) { prefs.getString("zones", null) == saved }
        assertEquals(saved.split("|"), viewModel.uiState.value.clocks.map { it.zoneId })
        assertEquals(null, viewModel.uiState.value.removedCity)
    }
}
