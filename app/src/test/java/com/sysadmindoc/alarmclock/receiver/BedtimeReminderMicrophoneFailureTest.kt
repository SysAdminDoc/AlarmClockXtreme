package com.sysadmindoc.alarmclock.receiver

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioRecord
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.service.BedtimeNoiseBaselineSampler
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** With the app open the bedtime reminder measures the room, and a microphone failure there ended the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class BedtimeReminderMicrophoneFailureTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val crashes = CopyOnWriteArrayList<Throwable>()
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> crashes += error }
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        unmockkObject(BedtimeNoiseBaselineSampler)
    }

    @Test
    fun `the reminder still posts and the app stays up`() {
        val measured = CountDownLatch(1)
        mockkObject(BedtimeNoiseBaselineSampler)
        every { BedtimeNoiseBaselineSampler.sampleAndPersist(any()) } answers {
            measured.countDown()
            throw IllegalStateException("microphone in use")
        }

        BedtimeReceiver().onReceive(context, Intent(BedtimeReceiver.ACTION_BEDTIME_REMINDER))

        assertNotNull(
            shadowOf(context.getSystemService(NotificationManager::class.java))
                .getNotification(BedtimeReceiver.NOTIFICATION_ID)
        )
        assertTrue("the reminder never measured the room", measured.await(20, TimeUnit.SECONDS))
        val deadline = System.nanoTime() + 1_000_000_000L
        while (crashes.isEmpty() && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(emptyList<Throwable>(), crashes.toList())
    }

    @Test
    @Config(sdk = [30], application = Application::class, shadows = [BrokenMicrophone::class])
    fun `a microphone that can't even be asked about measures nothing`() {
        shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)

        assertNull(BedtimeNoiseBaselineSampler.sampleAndPersist(context))

        assertEquals(0L, BedtimeNoiseBaselineSampler.readSnapshot(context).measuredAtMillis)
    }

    @Implements(AudioRecord::class)
    class BrokenMicrophone {
        companion object {
            @JvmStatic
            @Implementation
            @Suppress("UNUSED_PARAMETER")
            fun getMinBufferSize(sampleRateInHz: Int, channelConfig: Int, audioFormat: Int): Int =
                throw IllegalStateException("audio server died")
        }
    }
}
