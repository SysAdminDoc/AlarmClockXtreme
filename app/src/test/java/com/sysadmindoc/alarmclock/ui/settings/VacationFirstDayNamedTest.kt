package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.mockk
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class VacationFirstDayNamedTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `a last day in the past names today when no first day was picked`() {
        // Its last day is saved and its first day isn't, so the picker opens on a month gone by.
        val lastMonth = LocalDate.now().minusMonths(1).withDayOfMonth(15)
        val noon = lastMonth.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        composeRule.setContent {
            AlarmClockXtremeTheme {
                VacationModeSection(
                    state = SettingsUiState(settings = AppSettings(vacationStartMillis = 0, vacationEndMillis = noon)),
                    viewModel = mockk<SettingsViewModel>(relaxed = true)
                )
            }
        }

        composeRule.onNodeWithContentDescription(
            context.getString(
                R.string.settings_date_field_description,
                context.getString(R.string.settings_ends),
                medium(lastMonth)
            )
        ).performClick()
        val day = lastMonth.withDayOfMonth(14).format(DateTimeFormatter.ofPattern("MMMM d, yyyy"))
        composeRule.onNode(hasText(day, substring = true) and hasClickAction()).performClick()
        composeRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeRule.waitForIdle()

        val reason = context.getString(R.string.settings_vacation_last_day_refused, medium(LocalDate.now()))
        composeRule.onNodeWithContentDescription(reason).assertExists()
    }

    private fun medium(day: LocalDate): String =
        day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}
