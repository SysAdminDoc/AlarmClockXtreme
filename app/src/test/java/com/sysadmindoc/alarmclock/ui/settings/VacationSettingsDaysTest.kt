package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.domain.VacationDates
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.mockk
import io.mockk.verify
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class VacationSettingsDaysTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val viewModel = mockk<SettingsViewModel>(relaxed = true)
    private val originalZone = TimeZone.getDefault()
    private val first = LocalDate.of(2026, 12, 24)
    private val last = LocalDate.of(2026, 12, 28)

    @Before
    fun setUp() = TimeZone.setDefault(TimeZone.getTimeZone(NEW_YORK))

    @After
    fun tearDown() = TimeZone.setDefault(originalZone)

    @Test
    fun `picking a last day saves the end of that day and shows the days picked`() {
        show()
        composeRule.onNodeWithContentDescription(field(R.string.settings_starts, first)).assertExists()

        composeRule.onNodeWithContentDescription(field(R.string.settings_ends, last)).performClick()
        pick("December 30, 2026")

        verify {
            viewModel.setVacationMode(
                true,
                first.atStartOfDay(NEW_YORK).toInstant().toEpochMilli(),
                LocalDate.of(2026, 12, 31).atStartOfDay(NEW_YORK).toInstant().toEpochMilli() - 1
            )
        }
    }

    @Test
    fun `a last day before the first is refused with a reason`() {
        show()
        val reason = context.getString(R.string.settings_vacation_last_day_refused, medium(first))
        composeRule.onAllNodesWithContentDescription(reason).assertCountEquals(0)

        composeRule.onNodeWithContentDescription(field(R.string.settings_ends, last)).performClick()
        pick("December 20, 2026")

        composeRule.onNodeWithContentDescription(reason).assertExists()
        verify(exactly = 0) { viewModel.setVacationMode(any(), any(), any()) }
    }

    @Test
    fun `days saved by an older version are read as the days that were picked`() = runBlocking {
        val preferences = PreferencesManager(context)
        // The sanitizer runs on the way in and out, like it does for a restored backup.
        preferences.update {
            it.copy(
                vacationModeEnabled = true,
                vacationStartMillis = VacationDates.toPicker(first),
                vacationEndMillis = VacationDates.toPicker(last)
            )
        }
        val read = preferences.getCurrentSettings()
        assertEquals(VacationDates.window(first, last, NEW_YORK), VacationDates.Window(read.vacationStartMillis, read.vacationEndMillis))
    }

    private fun show() {
        val trip = VacationDates.window(first, last, NEW_YORK)
        composeRule.setContent {
            AlarmClockXtremeTheme {
                VacationModeSection(
                    state = SettingsUiState(
                        settings = AppSettings(
                            vacationModeEnabled = true,
                            vacationStartMillis = trip.startMillis,
                            vacationEndMillis = trip.endMillis
                        )
                    ),
                    viewModel = viewModel
                )
            }
        }
    }

    private fun pick(day: String) {
        composeRule.onNode(hasText(day, substring = true) and hasClickAction()).performClick()
        composeRule.onNodeWithText(context.getString(R.string.save)).performClick()
        composeRule.waitForIdle()
    }

    private fun medium(day: LocalDate): String =
        day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    private fun field(label: Int, day: LocalDate): String =
        context.getString(R.string.settings_date_field_description, context.getString(label), medium(day))

    private companion object {
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
    }
}
