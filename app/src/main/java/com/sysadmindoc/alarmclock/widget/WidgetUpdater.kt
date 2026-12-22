package com.sysadmindoc.alarmclock.widget

import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.sysadmindoc.alarmclock.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Utility to trigger widget refresh when alarm state changes.
 * Call from AlarmScheduler, AlarmService, etc.
 *
 * Uses a single process-scoped [SupervisorJob] instead of allocating a fresh
 * unrooted CoroutineScope per call (which leaked a Job each time the user
 * toggled an alarm).
 */
object WidgetUpdater {

    private const val PREVIEW_PREFS = "widget_preview_state"
    private const val KEY_PUBLISHED_STAMP = "published_stamp"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                NextAlarmWidget().updateAll(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // updateAll() does nothing when no widget is placed, so anything
                // thrown here is a real failure (#85 stayed on "Loading…"
                // without a trace). Log it; a widget refresh never stops the
                // alarm work that asked for it.
                Log.w(TAG, "Widget refresh failed", e)
            }
        }
    }

    /**
     * Publishes Glance 1.2.0 generated widget previews to the Android 15+ widget
     * picker once per app version, locale, and 12/24h format combination so the
     * system rate limit on [GlanceAppWidgetManager.setWidgetPreviews] is respected.
     */
    suspend fun publishPreviewIfNeeded(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT,
        publisher: suspend (Context) -> Int = { ctx ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                GlanceAppWidgetManager(ctx).setWidgetPreviews(NextAlarmWidgetReceiver::class)
            } else {
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_RATE_LIMITED
            }
        }
    ): Boolean {
        if (sdkInt < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        val appContext = context.applicationContext
        val stamp = previewStamp(appContext)
        val prefs = appContext.getSharedPreferences(PREVIEW_PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_PUBLISHED_STAMP, null) == stamp) return false

        return try {
            val result = publisher(appContext)
            if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) {
                prefs.edit().putString(KEY_PUBLISHED_STAMP, stamp).apply()
                true
            } else {
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widget preview publish failed", e)
            false
        }
    }

    internal fun previewStamp(context: Context): String =
        "${BuildConfig.VERSION_CODE}|${Locale.getDefault().toLanguageTag()}|${DateFormat.is24HourFormat(context)}"

    private const val TAG = "WidgetUpdater"
}
