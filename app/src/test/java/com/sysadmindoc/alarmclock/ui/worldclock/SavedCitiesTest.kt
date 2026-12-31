package com.sysadmindoc.alarmclock.ui.worldclock

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.widget.WidgetUpdater
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The World Clock screen and its widget read the same list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SavedCitiesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        mockkObject(WidgetUpdater)
        every { WidgetUpdater.requestWorldClockUpdate(any()) } just runs
    }

    @After
    fun tearDown() = unmockkObject(WidgetUpdater)

    private fun viewModel() = WorldClockViewModel(
        context,
        mockk(relaxed = true) { every { settings } returns flowOf(AppSettings()) }
    )

    @Test
    fun `adding, removing and undoing each refresh the widget`() {
        val viewModel = viewModel()

        viewModel.addZone("Asia/Kolkata")
        assertEquals("Asia/Kolkata", SavedCities.read(context).last())
        verify(exactly = 1) { WidgetUpdater.requestWorldClockUpdate(any()) }

        viewModel.removeZone("Asia/Kolkata")
        assertEquals(false, "Asia/Kolkata" in SavedCities.read(context))
        verify(exactly = 2) { WidgetUpdater.requestWorldClockUpdate(any()) }

        viewModel.undoRemoveZone(viewModel.uiState.value.removedCity!!)
        assertEquals("Asia/Kolkata", SavedCities.read(context).last())
        verify(exactly = 3) { WidgetUpdater.requestWorldClockUpdate(any()) }
    }

    @Test
    fun `an emptied list is still empty after a restart`() {
        val viewModel = viewModel()
        viewModel.uiState.value.clocks.forEach { viewModel.removeZone(it.zoneId) }

        assertEquals(emptyList<WorldClockEntry>(), viewModel().uiState.value.clocks)
        assertEquals(emptyList<String>(), SavedCities.read(context))
    }

    @Test
    fun `a new install starts with four cities and drops an unknown one`() {
        assertEquals(4, SavedCities.read(context).size)

        context.getSharedPreferences("world_clock_prefs", Context.MODE_PRIVATE).edit()
            .putString("zones", "Mars/Olympus_Mons|Asia/Tokyo").commit()
        assertEquals(listOf("Asia/Tokyo"), SavedCities.read(context))
    }
}
