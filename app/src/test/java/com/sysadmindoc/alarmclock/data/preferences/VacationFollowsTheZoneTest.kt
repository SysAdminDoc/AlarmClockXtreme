package com.sysadmindoc.alarmclock.data.preferences

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.domain.VacationDates
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A trip picked at home and spent somewhere else. The days were kept as two
 * instants, so in Tokyo a New York trip started at 2 PM and ended at 2 PM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class VacationFollowsTheZoneTest {
    private val preferences = PreferencesManager(ApplicationProvider.getApplicationContext())
    private val originalZone = TimeZone.getDefault()
    private val first = LocalDate.of(2026, 12, 24)
    private val last = LocalDate.of(2026, 12, 28)

    @After
    fun tearDown() = TimeZone.setDefault(originalZone)

    @Test
    fun `the days picked at home are whole days at the destination and back home`() = runBlocking {
        phoneIn(NEW_YORK)
        save(VacationDates.window(first, last, NEW_YORK))

        phoneIn(TOKYO)
        assertEquals(VacationDates.window(first, last, TOKYO), saved())

        // Any other setting changed on the trip saves the days again.
        preferences.update { it.copy(defaultSnoozeDuration = 7) }
        assertEquals(VacationDates.window(first, last, TOKYO), saved())

        phoneIn(NEW_YORK)
        assertEquals(VacationDates.window(first, last, NEW_YORK), saved())
    }

    @Test
    fun `no vacation stays no vacation in any zone`() = runBlocking {
        phoneIn(NEW_YORK)
        preferences.update { it.copy(vacationModeEnabled = false, vacationStartMillis = 0, vacationEndMillis = 0) }

        phoneIn(TOKYO)
        assertEquals(VacationDates.Window(0, 0), saved())
    }

    @Test
    fun `days saved before the zone was kept stay as they are`() {
        val trip = VacationDates.window(first, last, NEW_YORK)
        assertEquals(trip, VacationDates.follow(trip.startMillis, trip.endMillis, savedIn = null, zone = TOKYO))
    }

    private suspend fun save(trip: VacationDates.Window) = preferences.update {
        it.copy(
            vacationModeEnabled = true,
            vacationStartMillis = trip.startMillis,
            vacationEndMillis = trip.endMillis
        )
    }

    private suspend fun saved(): VacationDates.Window = preferences.getCurrentSettings().let {
        VacationDates.Window(it.vacationStartMillis, it.vacationEndMillis)
    }

    private fun phoneIn(zone: ZoneId) = TimeZone.setDefault(TimeZone.getTimeZone(zone))

    private companion object {
        val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
        val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
    }
}
