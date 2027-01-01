package com.sysadmindoc.alarmclock.ui.theme

import android.app.Application
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.navigation.ScreenMotion
import com.sysadmindoc.alarmclock.ui.navigation.screenMotion
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The accent and Reduce motion reached the main screens only; the screens an alarm opens ignored them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppThemeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `it follows the accent, Reduce motion and the 24-hour clock from Settings`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val preferences = EntryPointAccessors
            .fromApplication(app, AlarmClockApp.AppEntryPoint::class.java)
            .preferencesManager()
        var accent = Color.Unspecified
        var motion = true
        var is24Hour = false
        composeRule.setContent {
            AlarmClockAppTheme {
                accent = MaterialTheme.colorScheme.primary
                motion = LocalMotionEnabled.current
                is24Hour = LocalIs24HourClock.current
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(android.graphics.Color.parseColor(AppSettings().accentColor)), accent)
        assertTrue(motion)
        assertFalse(is24Hour)

        runBlocking {
            preferences.update { it.copy(accentColor = "#5BD49A", reduceMotionAndFlashing = true, is24HourFormat = true) }
        }
        composeRule.waitUntil(10_000L) { accent == Color(0xFF5BD49A) && !motion && is24Hour }
    }

    @Test
    fun `every activity takes its theme from Settings`() {
        val sources = listOf("src/main/java", "src/play/java")
            .map { path -> File(path).takeIf { it.isDirectory } ?: File("app/$path") }
        val hosts = sources.flatMap { it.walk().toList() }.filter { it.extension == "kt" }
            .associate { it.name to it.readText() }
            .filterValues { Regex("(?<![.@\\w])setContent \\{").containsMatchIn(it) }
        assertTrue("found only ${hosts.keys}", hosts.size >= 8)
        assertEquals(
            emptyList<String>(),
            hosts.filterValues { "AlarmClockAppTheme {" !in it || "AlarmClockXtremeTheme" in it }.keys.toList()
        )
    }

    @Test
    @Config(application = Application::class)
    fun `no surface falls back to Material's own colors`() {
        var accentHex by mutableStateOf<String?>(null)
        lateinit var scheme: ColorScheme
        composeRule.setContent {
            AlarmClockXtremeTheme(accentColorHex = accentHex) { scheme = MaterialTheme.colorScheme }
        }
        val material = darkColorScheme()
        val roles = mapOf<String, (ColorScheme) -> Color>(
            "background" to { it.background },
            "surface" to { it.surface },
            "surfaceVariant" to { it.surfaceVariant },
            "surfaceDim" to { it.surfaceDim },
            "surfaceBright" to { it.surfaceBright },
            "surfaceContainerLowest" to { it.surfaceContainerLowest },
            "surfaceContainerLow" to { it.surfaceContainerLow },
            "surfaceContainer" to { it.surfaceContainer },
            "surfaceContainerHigh" to { it.surfaceContainerHigh },
            "surfaceContainerHighest" to { it.surfaceContainerHighest },
            "surfaceTint" to { it.surfaceTint },
            "inverseSurface" to { it.inverseSurface },
            "inverseOnSurface" to { it.inverseOnSurface },
            "inversePrimary" to { it.inversePrimary },
            "primaryContainer" to { it.primaryContainer },
            "secondaryContainer" to { it.secondaryContainer },
            "tertiaryContainer" to { it.tertiaryContainer }
        )
        listOf(null, "#8F73FF", "#FF6F8A", "#FFB347", "#5BD49A", "#E0E4EA").forEach { hex ->
            accentHex = hex
            composeRule.waitForIdle()
            roles.forEach { (role, read) -> assertNotEquals("$role with accent $hex", read(material), read(scheme)) }
            assertTrue(
                "Undo on a snackbar with accent $hex",
                contrastRatio(scheme.inversePrimary, scheme.inverseSurface) >= 4.5f
            )
            assertTrue(
                "text on an accent container with accent $hex",
                contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f
            )
        }
    }

    @Test
    @Config(application = Application::class)
    fun `with Reduce motion on, screens cut and cards jump to their new size`() {
        assertEquals(
            ScreenMotion(EnterTransition.None, ExitTransition.None, EnterTransition.None, ExitTransition.None),
            screenMotion(enabled = false)
        )
        assertNotEquals(EnterTransition.None, screenMotion(enabled = true).enter)

        assertEquals(200.dp, cardHeightAFewFramesAfterGrowing(reduceMotion = true))
    }

    @Test
    @Config(application = Application::class)
    fun `with Reduce motion off, a card still grows smoothly`() {
        val height = cardHeightAFewFramesAfterGrowing(reduceMotion = false)
        assertTrue("$height", height > 40.dp && height < 200.dp)
    }

    private fun cardHeightAFewFramesAfterGrowing(reduceMotion: Boolean): Dp {
        var content by mutableStateOf(40.dp)
        composeRule.setContent {
            AlarmClockXtremeTheme(reduceMotionAndFlashing = reduceMotion) {
                AppSurfaceCard(
                    modifier = Modifier.testTag("card"),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                ) { Box(Modifier.height(content)) }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            content = 200.dp
            Snapshot.sendApplyNotifications()
        }
        repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
        return composeRule.onNodeWithTag("card").getUnclippedBoundsInRoot().height
    }
}
