package com.sysadmindoc.alarmclock.widget

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.ui.worldclock.SavedCities
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Locale

/**
 * The first saved cities with their own time and date. The launcher's
 * [android.widget.TextClock] keeps them right, so nothing here runs until the
 * cities or the 12/24-hour setting change.
 */
class WorldClockWidget(
    private val is24Hour: (Context) -> Flow<Boolean> = ::is24HourSetting
) : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val clockSetting = is24Hour(context)
        val savedCities = SavedCities.watch(context)
        val firstSetting = clockSetting.first()
        val firstCities = savedCities.first()
        provideContent {
            // Watched as well: an update that comes while this is still
            // running doesn't start provideGlance again.
            val cities by savedCities.collectAsState(firstCities)
            val use24Hour by clockSetting.collectAsState(firstSetting)
            WorldClockWidgetContent(cities, use24Hour)
        }
    }

    companion object {
        internal const val MAX_CITIES = 4
    }
}

class WorldClockWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WorldClockWidget()
}

private fun is24HourSetting(context: Context): Flow<Boolean> =
    EntryPointAccessors.fromApplication(context.applicationContext, AlarmClockApp.AppEntryPoint::class.java)
        .preferencesManager()
        .settings
        .map { it.is24HourFormat }

private val WidgetPadding = 12.dp
private val CityRowHeight = 36.dp

@Composable
private fun WorldClockWidgetContent(cities: List<String>, is24Hour: Boolean) {
    val context = LocalContext.current
    val openWorldClock = Intent(Intent.ACTION_VIEW, "acx://navigate/world_clock".toUri(), context, MainActivity::class.java)
    val rowHeight = CityRowHeight * context.resources.configuration.fontScale
    val rowsThatFit = ((LocalSize.current.height - WidgetPadding * 2) / rowHeight).toInt()
        .coerceIn(1, WorldClockWidget.MAX_CITIES)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(SurfaceDark)
            .cornerRadius(12.dp)
            .padding(WidgetPadding)
            .clickable(actionStartActivity(openWorldClock)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (cities.isEmpty()) {
            Text(
                text = context.getString(R.string.world_no_world_clocks_yet),
                style = TextStyle(color = ColorProvider(TextSecondary), fontSize = 14.sp)
            )
        }
        cities.take(rowsThatFit).forEach { zoneId ->
            AndroidRemoteViews(cityRow(context, zoneId, is24Hour), GlanceModifier.fillMaxWidth().defaultWeight())
        }
    }
}

private fun cityRow(context: Context, zoneId: String, is24Hour: Boolean): RemoteViews {
    val locale = phoneLocale(context)
    return RemoteViews(context.packageName, R.layout.widget_world_clock_city).apply {
        setTextViewText(R.id.widget_city_name, SavedCities.cityName(zoneId))
        setTextColor(R.id.widget_city_name, TextPrimary.toArgb())
        setTextColor(R.id.widget_city_date, TextMuted.toArgb())
        setTextColor(R.id.widget_city_time, TextPrimary.toArgb())
        setClock(R.id.widget_city_date, zoneId, AlarmTimeFormatter.bestPattern("EEEMMMd", "EEE, MMM d", locale))
        setClock(R.id.widget_city_time, zoneId, AlarmTimeFormatter.pattern(is24Hour, locale))
    }
}

/** One pattern for both of the clock's formats, so the app's 12/24-hour setting wins over the phone's. */
private fun RemoteViews.setClock(viewId: Int, zoneId: String, pattern: String) {
    setString(viewId, "setTimeZone", zoneId)
    setCharSequence(viewId, "setFormat12Hour", pattern)
    setCharSequence(viewId, "setFormat24Hour", pattern)
}

/** The launcher writes the day and month names in the phone's language, whatever language this app is set to. */
private fun phoneLocale(context: Context): Locale =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.getSystemService(LocaleManager::class.java)?.systemLocales?.get(0) ?: Locale.getDefault()
    } else {
        Locale.getDefault()
    }
