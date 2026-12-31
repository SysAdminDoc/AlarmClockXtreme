package com.sysadmindoc.alarmclock.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.flowOf

/**
 * What every activity wraps its screen in: the accent, Material You, the
 * expressive look and Reduce motion all come from Settings here, so no screen
 * can leave one out.
 */
@Composable
fun AlarmClockAppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    // A ringing or wake-check screen has to open whatever happens to its colors.
    val preferences = remember(context) {
        runCatching {
            EntryPointAccessors.fromApplication(context, AlarmClockApp.AppEntryPoint::class.java).preferencesManager()
        }.getOrNull()
    }
    val settings by remember(preferences) { preferences?.settings ?: flowOf(AppSettings()) }
        .collectAsStateWithLifecycle(preferences?.getCachedSettings() ?: AppSettings())
    AlarmClockXtremeTheme(
        accentColorHex = settings.accentColor,
        dynamicColor = settings.dynamicColorEnabled,
        expressiveMode = settings.expressiveModeEnabled,
        reduceMotionAndFlashing = settings.reduceMotionAndFlashing,
        content = content
    )
}
