package com.sysadmindoc.alarmclock.ui.alarmedit

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import io.mockk.coEvery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #80: the challenge sizes load into the editor, follow the grid, and save. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlarmEditChallengeSizesTest {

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
    fun `challenge sizes load, shrink with the grid and save with the alarm`() = runTest(dispatcher) {
        val fixture = AlarmEditViewModelFixture(context)
        coEvery { fixture.repository.getById(12L) } returns Alarm(
            id = 12L,
            hour = 6,
            minute = 0,
            challengeType = "MEMORY_PATTERN",
            challengeChain = "SIMON_SAYS,EMOJI_MEMORY",
            memoryGridSize = 4,
            memoryPatternLength = 10,
            simonSequenceLength = 7,
            emojiPairs = 6
        )
        val editor = fixture.editor(alarmId = 12L)
        advanceUntilIdle()

        val loaded = editor.uiState.value
        assertEquals(4, loaded.memoryGridSize)
        assertEquals(10, loaded.memoryPatternLength)
        assertEquals(7, loaded.simonSequenceLength)
        assertEquals(6, loaded.emojiPairs)

        // A 3 x 3 grid has 9 tiles, so a 10 tile pattern comes down to 9.
        editor.updateMemoryGridSize(3)
        advanceUntilIdle()
        assertEquals(9, editor.uiState.value.memoryPatternLength)
        editor.updateSimonSequenceLength(0)
        editor.updateEmojiPairs(10)

        editor.save {}
        advanceUntilIdle()

        val saved = fixture.savedAlarms.last()
        assertEquals(3, saved.memoryGridSize)
        assertEquals(9, saved.memoryPatternLength)
        assertEquals(0, saved.simonSequenceLength)
        assertEquals(10, saved.emojiPairs)
    }
}
