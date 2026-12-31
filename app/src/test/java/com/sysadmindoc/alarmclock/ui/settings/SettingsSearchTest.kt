package com.sysadmindoc.alarmclock.ui.settings

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings had no search over its six panes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class SettingsSearchTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `every row and section in the settings sources can be found`() {
        val folder = listOf("app/src", "src").map { File(it, "main/java/com/sysadmindoc/alarmclock/ui/settings") }
            .first { it.isDirectory }
        val labels = folder.listFiles { file -> file.name.endsWith(".kt") }!!
            .flatMap { rowLabels(it.readText().replace("\r\n", "\n")) }
            .toSet()
        assertTrue("the scan found only ${labels.size} labels", labels.size >= 100)

        val indexed = settingsSearchIndex.map { context.resources.getResourceEntryName(it.labelRes) }.toSet()
        assertEquals("rows missing from settingsSearchIndex", emptySet<String>(), labels - indexed)

        settingsSearchIndex.forEach { entry ->
            val label = context.getString(entry.labelRes)
            assertTrue(label, entry in searchSettings(label, settingsSearchIndex, context::getString))
        }
    }

    @Test
    fun `every entry names the pane its setting is on`() {
        composeRule.setContent { AlarmClockXtremeTheme { SettingsScreen(viewModel = viewModel()) } }
        val panes = mapOf(
            "readiness" to R.string.settings_wake_readiness,
            "defaults" to R.string.settings_pane_defaults,
            "integrations" to R.string.settings_pane_integrations,
            "personalization" to R.string.settings_pane_personalization,
            "backup" to R.string.settings_pane_backup,
            "utilities" to R.string.settings_pane_utilities
        )
        assertEquals(settingsSearchIndex.map { it.paneId }.toSet(), panes.keys)
        panes.forEach { (pane, title) ->
            tap(title)
            val shown = everyTextInTheList()
            settingsOnThisPhone(hasCoverDisplay = false).filter { it.paneId == pane }.forEach { entry ->
                val names = listOfNotNull(entry.labelRes, entry.nearRes).map(context::getString)
                assertTrue("$pane doesn't show $names", names.any { it in shown })
            }
            composeRule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
            composeRule.onNodeWithContentDescription(context.getString(R.string.settings_back_to_settings))
                .performClick()
            composeRule.waitForIdle()
        }
    }

    @Test
    fun `a result opens its pane at the row, and the search is still there after`() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { AlarmClockXtremeTheme { SettingsScreen(viewModel = viewModel()) } }
        composeRule.onNode(hasSetTextAction()).performTextInput("only phrases")
        composeRule.waitForIdle()

        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNode(hasSetTextAction()).assertTextContains("only phrases")
        val label = context.getString(R.string.settings_custom_phrases_only)
        composeRule.onNode(hasText(label)).performClick()

        val row = composeRule.onNode(hasText(label) and isToggleable())
        composeRule.waitUntil(10_000L) { runCatching { row.assertIsDisplayed() }.isSuccess }
        composeRule.waitForIdle()
        row.assertIsDisplayed()

        composeRule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        composeRule.onNodeWithContentDescription(context.getString(R.string.settings_back_to_settings)).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertTextContains("only phrases")
        composeRule.onNode(hasText(label)).assertExists()
    }

    @Test
    @Config(qualifiers = "w1100dp-h800dp")
    fun `the wide layout searches in its side list`() {
        composeRule.setContent { AlarmClockXtremeTheme { SettingsScreen(viewModel = viewModel()) } }
        composeRule.onNode(hasSetTextAction()).performTextInput("temperature")
        composeRule.waitForIdle()

        composeRule.onNode(hasText(context.getString(R.string.temperature_unit))).performClick()

        val row = composeRule.onNode(
            hasText(context.getString(R.string.temperature_unit)) and
                hasText(context.getString(R.string.settings_temperature_description))
        )
        composeRule.waitUntil(10_000L) { runCatching { row.assertIsDisplayed() }.isSuccess }
    }

    private fun viewModel() = SettingsScreenFixture(
        context,
        mockk(relaxed = true) { every { observeRecent(any()) } returns flowOf(emptyList()) }
    ).viewModel()

    private fun tap(label: Int) {
        val text = hasText(context.getString(label))
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(text)
        composeRule.onNode(text).performClick()
        composeRule.waitForIdle()
    }

    private fun everyTextInTheList(): Set<String> {
        val texts = mutableSetOf<String>()
        var index = 0
        while (runCatching {
                composeRule.onNode(hasScrollToNodeAction()).performScrollToIndex(index)
            }.isSuccess
        ) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true
            ).fetchSemanticsNodes().forEach { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.forEach { texts += it.text }
            }
            index++
        }
        assertTrue("only $index items", index > 1)
        return texts
    }

    /** The string names given as a label or title to the rows, fields and sections [source] draws. */
    private fun rowLabels(source: String): List<String> = ROW_CALL.findAll(source).mapNotNull { call ->
        val arguments = argumentsAt(source, call.range.last)
        NAMED_LABEL.find(arguments)?.groupValues?.get(1) ?: FIRST_LABEL.find(arguments)?.groupValues?.get(1)
    }.toList()

    private fun argumentsAt(source: String, open: Int): String {
        var depth = 0
        for (index in open until source.length) {
            when (source[index]) {
                '(', '{', '[' -> depth++
                ')', '}', ']' -> if (--depth == 0) return source.substring(open + 1, index)
            }
        }
        return ""
    }

    private companion object {
        val ROW_CALL = Regex(
            "(?<!fun )\\b(?:SettingsToggle|SettingsActionRow|SettingsInfo|UtilityShortcutCard|" +
                "BufferedSettingsTextField|HomeAssistantServiceField|DateField|SettingsGroup|AppSectionTitle)\\("
        )
        val NAMED_LABEL = Regex("^\\s*(?:[^{]*?,\\s*)?(?:label|title) = stringResource\\(R\\.string\\.(\\w+)\\)")
        val FIRST_LABEL = Regex("^\\s*stringResource\\(R\\.string\\.(\\w+)\\)")
    }
}
