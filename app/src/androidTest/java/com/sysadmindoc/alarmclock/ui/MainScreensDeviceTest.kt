package com.sysadmindoc.alarmclock.ui

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.MainActivity
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.ui.navigation.bottomNavItems
import com.sysadmindoc.alarmclock.util.ReliabilityDoctor
import dagger.hilt.android.EntryPointAccessors
import java.time.DayOfWeek
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith

/**
 * The main screens as the phone draws them, each put through the checks
 * Accessibility Scanner runs: touch target size, contrast, labels and
 * duplicates. Once at the normal font size and once at 200%.
 */
@RunWith(AndroidJUnit4::class)
class MainScreensDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val app = EntryPointAccessors.fromApplication(context, AlarmClockApp.AppEntryPoint::class.java)
    private val alarms = app.alarmRepository()
    private var savedId = 0L

    private val compose = createAndroidComposeRule<MainActivity>()

    /** Past the welcome pages, with one alarm that never rings during the run. */
    private val returningUser = object : ExternalResource() {
        override fun before() {
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            context.getSharedPreferences("app_prefs", 0).edit()
                .putBoolean("onboarding_complete_v1", true)
                .putBoolean("default_alarm_seeded", true)
                .commit()
            ReliabilityDoctor.markChecklistReviewed(context)
            savedId = runBlocking {
                alarms.getAll().forEach { alarms.deleteById(it.id) }
                alarms.save(
                    Alarm(
                        hour = 6,
                        minute = 30,
                        label = LABEL,
                        isEnabled = false,
                        repeatDays = setOf(DayOfWeek.SATURDAY)
                    )
                )
            }
        }

        override fun after() {
            runBlocking { alarms.deleteById(savedId) }
        }
    }

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(returningUser).around(compose)

    @Before
    fun checkEveryScreen() {
        compose.enableAccessibilityChecks()
    }

    @After
    fun normalFontSize() {
        shell("settings put system font_scale 1.0")
    }

    @Test
    fun everyTabPassesTheAccessibilityChecks() {
        openEveryTab()
    }

    @Test
    fun everyTabPassesTheAccessibilityChecksAtTwiceTheFontSize() {
        shell("settings put system font_scale 2.0")
        compose.waitUntil(10_000) {
            compose.activity.resources.configuration.fontScale == 2.0f
        }

        openEveryTab()
    }

    @Test
    fun theEditorPassesTheAccessibilityChecksAndSavesNothingOnBack() {
        compose.onNodeWithText(LABEL).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text(R.string.alarm_edit_save_changes)).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().tryPerformAccessibilityChecks()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.waitUntil(10_000) { compose.onAllNodesWithText(LABEL).fetchSemanticsNodes().isNotEmpty() }
        val saved = runBlocking { alarms.getById(savedId)!! }
        assertEquals(6 to 30, saved.hour to saved.minute)
        assertEquals(false, saved.isEnabled)
    }

    private fun openEveryTab() {
        val opened = bottomNavItems.count { tab ->
            val label = text(tab.labelRes)
            val button = compose.onAllNodes(hasText(label) and IS_TAB)
            // News and World can be hidden, and a hidden tab has nothing to check.
            if (button.fetchSemanticsNodes().isEmpty()) return@count false
            button.onFirst().performClick()
            compose.waitForIdle()
            compose.onNode(hasText(label) and IS_TAB and isSelected()).assertExists()
            compose.onRoot().tryPerformAccessibilityChecks()
            true
        }
        assertTrue("Only $opened tabs opened", opened >= 3)
    }

    private fun text(id: Int): String = compose.activity.getString(id)

    private fun shell(command: String) {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private companion object {
        const val LABEL = "Screens check"
        val IS_TAB = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
    }
}
