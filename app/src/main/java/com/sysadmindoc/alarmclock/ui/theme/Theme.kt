package com.sysadmindoc.alarmclock.ui.theme

import android.app.Activity
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.sysadmindoc.alarmclock.util.MotionPolicy

val LocalAccentColor = compositionLocalOf { AccentBlue }
val LocalExpressiveMode = compositionLocalOf { false }
val LocalMotionEnabled = compositionLocalOf { true }

/** [spec], or an instant change while motion is reduced. */
@Composable
fun <T> motionSpec(spec: FiniteAnimationSpec<T>): FiniteAnimationSpec<T> =
    if (LocalMotionEnabled.current) spec else snap()

data class AppShapeTokens(
    val card: Shape,
    val tile: Shape,
    val chip: Shape,
    val iconContainer: Shape,
    val bottomNav: Shape
)

private val StandardShapeTokens = AppShapeTokens(
    card = RoundedCornerShape(8.dp),
    tile = RoundedCornerShape(8.dp),
    chip = RoundedCornerShape(8.dp),
    iconContainer = RoundedCornerShape(8.dp),
    bottomNav = RoundedCornerShape(8.dp)
)

private val ExpressiveShapeTokens = AppShapeTokens(
    card = RoundedCornerShape(12.dp),
    tile = RoundedCornerShape(10.dp),
    chip = RoundedCornerShape(8.dp),
    iconContainer = RoundedCornerShape(12.dp),
    bottomNav = RoundedCornerShape(12.dp)
)

val LocalAppShapeTokens = compositionLocalOf { StandardShapeTokens }

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp)
)

private val ExpressiveMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

private val DarkColorScheme = darkColorScheme(
    primary = BluePrimary,
    onPrimary = TextPrimary,
    primaryContainer = BlueDark,
    onPrimaryContainer = TextPrimary,
    secondary = BlueLight,
    onSecondary = TextPrimary,
    secondaryContainer = SurfaceLight,
    onSecondaryContainer = TextPrimary,
    tertiary = SnoozeYellow,
    onTertiary = SurfaceDark,
    tertiaryContainer = SurfaceLight,
    onTertiaryContainer = TextPrimary,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    inverseSurface = TextPrimary,
    inverseOnSurface = SurfaceDark,
    inversePrimary = BlueDark,
    error = AccentRed,
    // Near-white on the light coral measured about 2.3:1; the dark label clears AA.
    onError = accentForeground(AccentRed),
    outline = TextMuted,
    outlineVariant = SurfaceLight,
    surfaceTint = BluePrimary,
).withAppSurfaces()

/**
 * Material paints its own purple-gray for any surface role left out, and
 * menus, dialogs, sheets and time pickers each read a different one.
 */
private fun ColorScheme.withAppSurfaces() = copy(
    background = SurfaceDark,
    surface = SurfaceMedium,
    surfaceVariant = SurfaceCard,
    surfaceDim = SurfaceDark,
    surfaceBright = SurfaceLight,
    surfaceContainerLowest = SurfaceDark,
    surfaceContainerLow = SurfaceMedium,
    // Menus. They open over cards, so a card's own color would hide their edge.
    surfaceContainer = SurfaceLight,
    // Dialogs, the same as the ones that name a color themselves.
    surfaceContainerHigh = SurfaceMedium,
    surfaceContainerHighest = SurfaceLight
)

@Composable
fun AlarmClockXtremeTheme(
    accentColorHex: String? = null,
    dynamicColor: Boolean = false,
    expressiveMode: Boolean = false,
    reduceMotionAndFlashing: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    var animatorDurationScale by remember(context) {
        mutableFloatStateOf(MotionPolicy.animatorDurationScale(context))
    }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animatorDurationScale = MotionPolicy.animatorDurationScale(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val motionEnabled = MotionPolicy.allowsMotion(reduceMotionAndFlashing, animatorDurationScale)
    val parsedAccent = if (accentColorHex != null && accentColorHex.startsWith("#")) {
        try { Color(android.graphics.Color.parseColor(accentColorHex)) } catch (_: Exception) { AccentBlue }
    } else AccentBlue

    val supportsDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val baseColorScheme = if (supportsDynamic) {
        // Material You: derive the palette from the user's wallpaper. Keep the
        // app's deep-dark surfaces so the identity of the dark theme isn't lost.
        dynamicDarkColorScheme(context).withAppSurfaces()
    } else {
        // The accent replaces primary and secondary outright, so the "on"
        // colours have to be derived from it — a fixed near-white label was
        // invisible on the lighter presets (mono measured 1.2:1).
        val accentOn = accentForeground(parsedAccent)
        DarkColorScheme.copy(
            primary = parsedAccent,
            onPrimary = accentOn,
            secondary = parsedAccent,
            onSecondary = accentOn,
            primaryContainer = accentShade(parsedAccent),
            inversePrimary = accentShade(parsedAccent),
            surfaceTint = parsedAccent
        )
    }
    val accent = if (supportsDynamic) baseColorScheme.primary else parsedAccent
    val colorScheme = if (expressiveMode) {
        baseColorScheme.copy(
            secondary = SnoozeYellow,
            onSecondary = accentForeground(SnoozeYellow),
            tertiary = DismissGreen,
            onTertiary = accentForeground(DismissGreen),
            surfaceTint = accent
        )
    } else {
        baseColorScheme
    }
    val materialShapes = if (expressiveMode) ExpressiveMaterialShapes else AppShapes
    val appShapeTokens = if (expressiveMode) ExpressiveShapeTokens else StandardShapeTokens

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            // `view.context as Activity` would crash in any non-Activity host
            // (preview, ContextWrapper from a service, etc.). Bail safely.
            val window = (view.context as? Activity)?.window ?: return@SideEffect

            // v1.5.2: The direct `statusBarColor` / `navigationBarColor`
            // setters were deprecated in Android 15 (API 35) because edge-
            // to-edge is now enforced system-wide and the host activities
            // already call `enableEdgeToEdge()`. Keep the setters for
            // older OS versions so nav-bar contrast stays correct below
            // the transparent region, but suppress the deprecation noise
            // and skip the call on API 35+ where it is a no-op.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = SurfaceDark.toArgb()
            }

            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    CompositionLocalProvider(
        LocalAccentColor provides accent,
        LocalExpressiveMode provides expressiveMode,
        LocalMotionEnabled provides motionEnabled,
        LocalAppShapeTokens provides appShapeTokens
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = materialShapes,
            content = content
        )
    }
}
