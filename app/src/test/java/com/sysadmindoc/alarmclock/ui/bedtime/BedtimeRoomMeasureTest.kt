package com.sysadmindoc.alarmclock.ui.bedtime

import android.app.Application
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.health.HealthConnectSleepRepository
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.PreSleepTagRepository
import com.sysadmindoc.alarmclock.data.repository.SnoreEventRepository
import com.sysadmindoc.alarmclock.service.BedtimeNoiseBaselineSampler
import com.sysadmindoc.alarmclock.service.BedtimeNoiseBaselineSnapshot
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Every visit to Bedtime recorded 700 ms of room sound, so Android's green
 * microphone dot flashed whenever someone just looked at the screen. Coming
 * back to Bedtime now only reads the last measurement, and the microphone
 * opens when the room card is tapped.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BedtimeRoomMeasureTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val reads = AtomicInteger()
    private val opened = mutableListOf<BedtimeViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(BedtimeNoiseBaselineSampler)
        every { BedtimeNoiseBaselineSampler.sampleAndPersist(any()) } returns null
        every { BedtimeNoiseBaselineSampler.readSnapshot(any()) } answers {
            reads.incrementAndGet()
            BedtimeNoiseBaselineSnapshot()
        }
    }

    @After
    fun tearDown() {
        // A read still on its way finds the fake gone, and the next test that
        // uses runTest is the one that fails.
        runBlocking {
            withTimeout(20_000) { opened.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        }
        unmockkObject(BedtimeNoiseBaselineSampler)
        Dispatchers.resetMain()
    }

    private fun viewModel(): BedtimeViewModel {
        val preferences = mockk<PreferencesManager>(relaxed = true) {
            coEvery { getCurrentSettings() } returns AppSettings()
            every { settings } returns flowOf(AppSettings())
        }
        val alarms = mockk<AlarmRepository>(relaxed = true) {
            coEvery { getNextAlarm() } returns null
        }
        val tags = mockk<PreSleepTagRepository>(relaxed = true) {
            every { observeForDate(any()) } returns flowOf(emptyList())
            coEvery { readCorrelations(any()) } returns emptyList()
        }
        val snores = mockk<SnoreEventRepository>(relaxed = true) {
            every { observeRecent(any()) } returns flowOf(emptyList())
        }
        return BedtimeViewModel(
            context, alarms, preferences, mockk<HealthConnectSleepRepository>(relaxed = true), tags, snores
        ).also { opened += it }
    }

    /** The IO work finishes off the main thread; wait for it with a deadline. */
    private fun settle(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `coming back to Bedtime reads the last measurement without recording`() {
        val vm = viewModel()
        settle { reads.get() >= 1 } // the first load

        vm.refreshBedtimeDndStatus() // what ON_RESUME calls
        settle { reads.get() >= 2 }

        assertTrue("the resume refresh never reached the room card", reads.get() >= 2)
        verify(exactly = 0) { BedtimeNoiseBaselineSampler.sampleAndPersist(any()) }
    }

    @Test
    fun `tapping the room card measures once and clears the listening state`() {
        // Listening lasts until both taps are in, or a fast machine finishes the first one early.
        val bothTapped = CountDownLatch(1)
        every { BedtimeNoiseBaselineSampler.sampleAndPersist(any()) } answers {
            bothTapped.await(5, TimeUnit.SECONDS)
            null
        }
        val vm = viewModel()

        vm.measureRoomNoise()
        vm.measureRoomNoise() // a second tap while it listens does nothing
        bothTapped.countDown()
        settle { !vm.uiState.value.measuringRoomNoise }

        verify(exactly = 1) { BedtimeNoiseBaselineSampler.sampleAndPersist(any()) }
        assertFalse(vm.uiState.value.measuringRoomNoise)
    }
}
