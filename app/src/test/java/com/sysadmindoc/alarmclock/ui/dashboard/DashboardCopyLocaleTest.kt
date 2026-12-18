package com.sysadmindoc.alarmclock.ui.dashboard

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The UV band, the air-quality advice and the weather and calendar errors on
 * the dashboard were built from English literals in the view model.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "ja")
class DashboardCopyLocaleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `UV index names its band in Japanese`() {
        assertEquals("2 · 低い", formatUvIndex(context, 2.0))
        assertEquals("9 · 非常に高い", formatUvIndex(context, 9.0))
        assertEquals("12 · 極めて高い", formatUvIndex(context, 12.0))
        assertEquals("", formatUvIndex(context, null))
    }

    @Test
    fun `air quality advice reads in Japanese`() {
        assertEquals(
            "良い" to "ほとんどの人にとって快適な空気の質です。",
            describeUsAqiBand(context, 40)
        )
        assertEquals(
            "汚染物質の詳細は、提供元が報告したときに表示されます。",
            describeUsAqiBand(context, null).second
        )
    }

    @Test
    fun `weather and calendar errors read in Japanese`() {
        listOf(
            R.string.dashboard_tap_location_to_set_city,
            R.string.dashboard_refresh_failed_showing_saved,
            R.string.dashboard_weather_unavailable
        ).forEach { id ->
            val text = context.getString(id)
            assertEquals("Expected Japanese text: $text", true, text.any { it.code > 0x2E80 })
        }
    }
}
