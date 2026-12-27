package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.os.Looper
import android.service.quicksettings.Tile
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.SkippedOccurrences
import com.sysadmindoc.alarmclock.receiver.SkipNextReceiver
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import dagger.hilt.android.EntryPointAccessors
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The tile skips the alarm itself, so nothing is left waiting on a broadcast once the shade closes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SkipNextAlarmTileTest {

    private lateinit var app: Application
    private lateinit var repository: AlarmRepository
    private var id = 0L

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        repository = EntryPointAccessors.fromApplication(app, AlarmClockApp.AppEntryPoint::class.java)
            .alarmRepository()
    }

    @After
    fun tearDown() {
        await { repository.deleteById(id) }
        SkippedOccurrences.clear(app, id)
        AlarmRuntimeState.clear(app, id)
    }

    @Test
    fun `a tap skips the alarm without a broadcast and shows the next ring`() {
        val tomorrow = LocalDateTime.now().plusDays(1).toLocalDate().atTime(7, 0)
        id = await {
            repository.save(
                Alarm(
                    hour = 7,
                    minute = 0,
                    isEnabled = true,
                    repeatDays = DayOfWeek.entries.toSet(),
                    nextTriggerTime = tomorrow.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                )
            )
        }
        val service = Robolectric.buildService(SkipNextAlarmTileService::class.java).create().get()
        service.onStartListening()
        waitFor("the tile to show the alarm") { service.qsTile.label == skipLabel(tomorrow) }

        service.onClick()

        waitFor("the tile to show the next ring") { service.qsTile.label == skipLabel(tomorrow.plusDays(1)) }
        assertEquals(Tile.STATE_ACTIVE, service.qsTile.state)
        assertTrue(
            "the skip went through a broadcast",
            shadowOf(app).broadcastIntents.none { it.component?.className == SkipNextReceiver::class.java.name }
        )
    }

    private fun skipLabel(ring: LocalDateTime) = app.getString(
        R.string.tile_skip,
        ring.format(DateTimeFormatter.ofPattern(AlarmTimeFormatter.dateTimePattern("EEE", "EEE ", false)))
    )

    private fun waitFor(what: String, met: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000L
        while (!met()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun <T> await(block: suspend () -> T): T {
        val job = CoroutineScope(Dispatchers.IO).async { block() }
        waitFor("the database") { job.isCompleted }
        return runBlocking { job.await() }
    }
}
