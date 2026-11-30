package com.sysadmindoc.alarmclock.ui.alarmedit

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlarmEditSavedReferenceTest {

    private val dispatcher = StandardTestDispatcher()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `picking saved tags adds each to the end of the alarm tag list`() = runTest(dispatcher) {
        val editor = AlarmEditViewModelFixture(context).editor()
        advanceUntilIdle()

        editor.applySavedReference(SavedReference(id = "a", type = "NFC", name = "Kitchen", value = "04a1"))
        editor.applySavedReference(SavedReference(id = "b", type = "NFC", name = "Hall", value = "04:B2"))
        // uiState is derived on the main dispatcher, so it catches up only once that runs.
        advanceUntilIdle()

        assertEquals("04a1\tKitchen\n04b2\tHall", editor.uiState.value.nfcTagId)
    }

    @Test
    fun `picking a saved code or network fills that field`() = runTest(dispatcher) {
        val editor = AlarmEditViewModelFixture(context).editor()
        advanceUntilIdle()

        editor.applySavedReference(SavedReference(id = "c", type = "BARCODE", name = "Coffee", value = "5901234123457"))
        editor.applySavedReference(SavedReference(id = "w", type = "WIFI", name = "Home", value = "HomeNet"))
        advanceUntilIdle()

        assertEquals("5901234123457", editor.uiState.value.barcodeValue)
        assertEquals("HomeNet", editor.uiState.value.wifiDismissSsid)
    }

    @Test
    fun `an alarm keeps its own copy of a picked photo`() = runTest(dispatcher) {
        val savedPhoto = File(context.filesDir, "photo_ref_desk.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val fixture = AlarmEditViewModelFixture(context)
        val editor = fixture.editor()
        advanceUntilIdle()
        editor.updateChallengeType("PHOTO_MATCH")

        editor.applySavedReference(
            SavedReference(id = "desk", type = "PHOTO", name = "Desk", value = savedPhoto.absolutePath)
        )
        editor.save {}
        advanceUntilIdle()
        // Deleting the saved photo must not leave the alarm pointing at nothing,
        // since a missing reference photo lets any picture pass.
        savedPhoto.delete()

        val alarmPhoto = File(fixture.savedAlarms.single().photoMatchUri)
        assertNotEquals(savedPhoto.absolutePath, alarmPhoto.absolutePath)
        assertTrue(alarmPhoto.readBytes().contentEquals(byteArrayOf(4, 5, 6)))
    }

    @Test
    fun `a value typed into the editor can be saved for other alarms`() = runTest(dispatcher) {
        val fixture = AlarmEditViewModelFixture(context, AppSettings())
        val editor = fixture.editor()
        advanceUntilIdle()

        editor.saveReferenceForReuse(SavedReferenceType.BARCODE, value = " 5901234123457 ", name = "Coffee")
        editor.saveReferenceForReuse(SavedReferenceType.NFC, value = "04:A1", name = "Kitchen")
        advanceUntilIdle()

        val saved = SavedReferences.decode(fixture.settingsFlow.value.savedChallengeReferences)
        assertEquals(listOf("BARCODE" to "5901234123457", "NFC" to "04a1"), saved.map { it.type to it.value })
        assertEquals(listOf("Coffee", "Kitchen"), saved.map { it.name })
        assertEquals(saved, editor.savedReferences.value)
    }
}
