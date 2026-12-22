package com.sysadmindoc.alarmclock.widget

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NextAlarmWidgetPreviewTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("widget_preview_state", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `previewData builds localized sample alarm within 24 hours`() {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        val data24 = NextAlarmWidget.previewData(context)
        assertEquals("07:00", data24.timeFormatted)
        assertEquals(context.getString(R.string.default_alarm_label), data24.label)
        assertTrue(data24.dayFormatted.isNotBlank())
        assertTrue(data24.remaining.isNotBlank())
        assertTrue(data24.isWithin24Hours)

        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
        val data12 = NextAlarmWidget.previewData(context)
        assertTrue("Expected 12h time, got ${data12.timeFormatted}", data12.timeFormatted.contains("7:00"))
    }

    @Test
    fun `publishPreviewIfNeeded skips pre-API-35 devices`() = runTest {
        var calls = 0
        val published = WidgetUpdater.publishPreviewIfNeeded(
            context = context,
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            publisher = {
                calls++
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            }
        )
        assertFalse(published)
        assertEquals(0, calls)
    }

    @Test
    fun `publishPreviewIfNeeded caches success stamp and retries after rate limit`() = runTest {
        var calls = 0
        val first = WidgetUpdater.publishPreviewIfNeeded(
            context = context,
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            publisher = {
                calls++
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_RATE_LIMITED
            }
        )
        assertFalse(first)
        assertEquals(1, calls)

        // Rate-limited attempt must not stamp prefs, so a later launch retries.
        val second = WidgetUpdater.publishPreviewIfNeeded(
            context = context,
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            publisher = {
                calls++
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            }
        )
        assertTrue(second)
        assertEquals(2, calls)

        // Subsequent launch with same version/locale/format skips the rate-limited OS call.
        val third = WidgetUpdater.publishPreviewIfNeeded(
            context = context,
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            publisher = {
                calls++
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            }
        )
        assertFalse(third)
        assertEquals(2, calls)
    }
}
