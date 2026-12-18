package com.sysadmindoc.alarmclock.ui.alarmedit

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A barcode, Wi-Fi, photo, step or squat challenge added only as a chain step
 * had nowhere to set its value: those fields showed only when it was the
 * alarm's main challenge, while the chain warned that the value was missing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h780dp")
class ChainReferenceFieldsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun showDismissPage(state: AlarmEditUiState) {
        val viewModel = mockk<AlarmEditViewModel>(relaxed = true) {
            every { savedReferences } returns MutableStateFlow(emptyList())
        }
        composeRule.setContent {
            AlarmClockXtremeTheme {
                LazyColumn {
                    alarmEditDismissSections(
                        AlarmEditorPage.DISMISS, state, viewModel, context, {}, {}, "", {}, "", {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertShown(label: String) {
        composeRule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText(label))
        composeRule.onAllNodesWithText(label).onFirst().fetchSemanticsNode()
    }

    private fun mathWithChain(chain: String, state: AlarmEditUiState = AlarmEditUiState()) =
        state.copy(challengeType = "MATH_MEDIUM", challengeChain = chain)

    @Test
    fun `a barcode chain step gets its value field and scan button`() {
        showDismissPage(mathWithChain("BARCODE_SCAN"))
        assertShown(context.getString(R.string.alarm_edit_barcode_value))
        assertShown(context.getString(R.string.alarm_edit_barcode_open_link))
    }

    @Test
    fun `a Wi-Fi chain step gets its network field`() {
        showDismissPage(mathWithChain("WIFI_CONNECT"))
        assertShown(context.getString(R.string.alarm_edit_wifi_name))
    }

    @Test
    fun `a photo chain step gets its reference photo buttons`() {
        showDismissPage(mathWithChain("PHOTO_MATCH"))
        assertShown(context.getString(R.string.alarm_edit_reference_photo))
        assertShown(context.getString(R.string.alarm_edit_photo_from_gallery))
    }

    @Test
    fun `step and squat chain steps get their counts`() {
        showDismissPage(mathWithChain("WALK_STEPS,SQUAT"))
        assertShown(context.getString(R.string.alarm_edit_steps_required))
        assertShown(context.getString(R.string.alarm_edit_squats_required))
    }

    @Test
    fun `the missing value warning goes once the chain step has its value`() {
        showDismissPage(mathWithChain("BARCODE_SCAN", AlarmEditUiState(barcodeValue = "4006381333931")))
        assertShown(context.getString(R.string.alarm_edit_barcode_value))
        val warning = context.getString(R.string.alarm_edit_missing_references, "")
            .substringBefore(".").trim()
        assertEquals(0, composeRule.onAllNodes(hasText(warning, substring = true)).fetchSemanticsNodes().size)
    }
}
