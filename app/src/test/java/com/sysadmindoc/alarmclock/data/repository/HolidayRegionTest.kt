package com.sysadmindoc.alarmclock.data.repository

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.remote.HolidayApi
import com.sysadmindoc.alarmclock.data.remote.HolidayDto
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Holiday skip silenced an alarm on any state's holiday: Good Friday is off in
 * ten states, and every US alarm stayed quiet. Rows are Nager.Date's for 2027.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class HolidayRegionTest {

    private lateinit var context: Context
    private var settings = AppSettings(holidayAutoSkipEnabled = true, holidayCountryCode = "US")
    private val preferencesManager = mockk<PreferencesManager>()
    private var offline = false
    private val fetched = mutableListOf<String>()

    private val api = object : HolidayApi {
        override suspend fun getPublicHolidays(year: Int, countryCode: String): List<HolidayDto> {
            if (offline) throw IOException("offline")
            fetched += "$countryCode $year"
            if (year != 2027) return emptyList()
            return parse(if (countryCode == "GB") UK else US)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        coEvery { preferencesManager.getCurrentSettings() } answers { settings }
    }

    @After
    fun tearDown() {
        context.filesDir.listFiles { f -> f.name.startsWith("holiday_cache") }?.forEach { it.delete() }
    }

    private fun parse(json: String): List<HolidayDto> {
        val type = Types.newParameterizedType(List::class.java, HolidayDto::class.java)
        return Moshi.Builder().build().adapter<List<HolidayDto>>(type).fromJson(json)!!
    }

    private fun repository() = HolidayRepository(context, api, preferencesManager)

    private fun HolidayRepository.on(month: Int, day: Int) = runBlocking {
        holidayName(LocalDate.of(2027, month, day))
    }

    @Test
    fun `without a region only nationwide public holidays count`() {
        val holidays = repository()

        assertEquals("Thanksgiving Day", holidays.on(11, 25))
        assertNull("ten states have Good Friday off, not the country", holidays.on(3, 26))
        assertNull("Truman Day is Missouri's", holidays.on(5, 8))
        assertNull("banks close on Columbus Day, most people work", holidays.on(10, 11))
        assertFalse(runBlocking { holidays.isHoliday(LocalDate.of(2027, 3, 26)) })
        assertTrue(runBlocking { holidays.isHoliday(LocalDate.of(2027, 11, 25)) })
    }

    @Test
    fun `a region adds its own public holidays`() {
        settings = settings.copy(holidayRegionCode = "NJ")
        val holidays = repository()

        assertEquals("Good Friday", holidays.on(3, 26))
        assertEquals("Columbus Day", holidays.on(10, 11))
        assertEquals("Thanksgiving Day", holidays.on(11, 25))
    }

    @Test
    fun `a region's optional, school and observance days don't count`() {
        settings = settings.copy(holidayRegionCode = "TX")
        assertNull("Good Friday is optional in Texas", repository().on(3, 26))

        settings = settings.copy(holidayRegionCode = "MO")
        assertNull("schools and offices only", repository().on(5, 8))
        assertNull("an observance", repository().on(2, 12))
    }

    @Test
    fun `changing the region needs no new download`() {
        val holidays = repository()
        assertNull(holidays.on(3, 26))

        settings = settings.copy(holidayRegionCode = "TN")

        assertEquals("Good Friday", holidays.on(3, 26))
        assertEquals(listOf("US 2027"), fetched)
    }

    @Test
    fun `a holiday that names every region is nationwide`() {
        settings = settings.copy(holidayCountryCode = "GB")
        val holidays = repository()

        assertEquals("New Year's Day", holidays.on(1, 1))
        assertNull("Scotland has no Easter Monday", holidays.on(3, 29))

        settings = settings.copy(holidayRegionCode = "ENG")
        assertEquals("Easter Monday", holidays.on(3, 29))
    }

    @Test
    fun `a new country picked while offline doesn't keep the old one's holidays`() {
        val holidays = repository()
        assertEquals("Thanksgiving Day", holidays.on(11, 25))

        offline = true
        settings = settings.copy(holidayCountryCode = "GB")
        assertNull(holidays.on(11, 25))

        offline = false
        assertEquals("the UK list loads once there's a connection", "New Year's Day", holidays.on(1, 1))
    }

    @Test
    fun `the saved list answers after a restart without a connection`() {
        settings = settings.copy(holidayRegionCode = "NJ")
        repository().on(11, 25)
        offline = true

        val restarted = repository()

        assertEquals("Thanksgiving Day", restarted.on(11, 25))
        assertEquals("Good Friday", restarted.on(3, 26))
        assertNull(restarted.on(3, 25))
    }

    @Test
    fun `the first cache, which mixed every state's days, isn't read`() {
        File(context.filesDir, "holiday_cache.txt").writeText("2027-03-26\n2027-11-25")
        File(context.filesDir, "holiday_cache_meta.txt").writeText("US|${System.currentTimeMillis()}|2027")

        assertNull(repository().on(3, 26))

        assertFalse(File(context.filesDir, "holiday_cache.txt").exists())
        assertFalse(File(context.filesDir, "holiday_cache_meta.txt").exists())
    }

    @Test
    fun `a second year is added to the first`() {
        val holidays = repository()
        assertEquals("Thanksgiving Day", holidays.on(11, 25))
        assertNull(runBlocking { holidays.holidayName(LocalDate.of(2028, 1, 3)) })

        assertEquals("Thanksgiving Day", holidays.on(11, 25))
        assertEquals(listOf("US 2027", "US 2028"), fetched)
    }

    private companion object {
        fun row(date: String, name: String, country: String, regions: String?, types: String): String {
            val counties = regions?.split(" ")?.joinToString(",", "[", "]") { "\"$country-$it\"" } ?: "null"
            val kinds = types.split(" ").joinToString(",", "[", "]") { "\"$it\"" }
            return """{"date":"$date","localName":"$name","name":"$name","countryCode":"$country","fixed":false,""" +
                """"global":${regions == null},"counties":$counties,"launchYear":null,"types":$kinds}"""
        }

        val US = listOf(
            row("2027-02-12", "Lincoln's Birthday", "US", "CA CT IL IN KY MI NY MO OH", "Observance"),
            row("2027-03-26", "Good Friday", "US", "CT DE HI IN KY LA NC ND NJ TN", "Public"),
            row("2027-03-26", "Good Friday", "US", "TX", "Optional"),
            row("2027-05-08", "Truman Day", "US", "MO", "School Authorities"),
            row("2027-10-11", "Columbus Day", "US", "NJ NY PA", "Public"),
            row("2027-10-11", "Columbus Day", "US", null, "Bank"),
            row("2027-11-25", "Thanksgiving Day", "US", null, "Public Bank")
        ).joinToString(",", "[", "]")

        val UK = listOf(
            row("2027-01-01", "New Year's Day", "GB", "ENG NIR SCT WLS", "Public"),
            row("2027-01-02", "2 January", "GB", "SCT", "Public"),
            row("2027-03-29", "Easter Monday", "GB", "ENG WLS NIR", "Public")
        ).joinToString(",", "[", "]")
    }
}
