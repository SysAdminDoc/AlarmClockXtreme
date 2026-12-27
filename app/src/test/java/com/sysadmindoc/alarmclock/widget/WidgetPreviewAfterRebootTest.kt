package com.sysadmindoc.alarmclock.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Android 15 drops generated previews on a restart; the saved stamp then blocked new ones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetPreviewAfterRebootTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val provider = AppWidgetProviderInfo().apply {
        this.provider = ComponentName(context, NextAlarmWidgetReceiver::class.java)
    }
    private var published = 0

    @Before
    fun setUp() {
        context.getSharedPreferences("widget_preview_state", Context.MODE_PRIVATE).edit()
            .putString("published_stamp", WidgetUpdater.previewStamp(context)).commit()
        shadowOf(AppWidgetManager.getInstance(context)).addInstalledProvidersForProfile(null, provider)
    }

    @Test
    fun `a preview the system forgot is published again`() = runTest {
        provider.generatedPreviewCategories = 0
        assertTrue(launchApp())
        assertEquals(1, published)
    }

    @Test
    fun `a preview the system still has isn't published twice`() = runTest {
        provider.generatedPreviewCategories = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        assertFalse(launchApp())
        assertEquals(0, published)
    }

    @Test
    fun `a preview from another version is replaced`() = runTest {
        provider.generatedPreviewCategories = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        context.getSharedPreferences("widget_preview_state", Context.MODE_PRIVATE).edit()
            .putString("published_stamp", "1|en-US|false").commit()
        assertTrue(launchApp())
        assertEquals(1, published)
    }

    private suspend fun launchApp() = WidgetUpdater.publishPreviewIfNeeded(
        context = context,
        sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
        publisher = {
            published++
            GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
        }
    )
}
