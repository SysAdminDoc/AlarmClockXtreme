package com.sysadmindoc.alarmclock.data.backup

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.time.DayOfWeek
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #67: restoring a backup with Replace cancels and rewrites every
 * alarm on the phone, so it ended a snoozed alarm that needs a challenge to
 * stop without the challenge. Adding a backup's alarms leaves the phone's
 * own alone and still works.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class BackupImportSnoozedChallengeTest {

    private lateinit var context: Context
    private val repository = mockk<AlarmRepository>(relaxed = true)
    private val preferencesManager = mockk<PreferencesManager>(relaxed = true)
    private val scheduler = mockk<AlarmScheduler>(relaxed = true)

    private val gated = Alarm(
        id = ALARM_ID,
        hour = 7,
        minute = 0,
        isEnabled = true,
        repeatDays = setOf(DayOfWeek.MONDAY),
        challengeType = "MATH_HARD",
        nextTriggerTime = System.currentTimeMillis() + 9 * 60_000L
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        coEvery { preferencesManager.getCurrentSettings() } returns AppSettings()
        coEvery { repository.getAll() } returns listOf(gated)
        coEvery { repository.save(any()) } returns 900L
        AlarmRuntimeState.setSnoozeCount(context, ALARM_ID, 1)
        AlarmRuntimeState.setSnoozedUntil(context, ALARM_ID, gated.nextTriggerTime)
    }

    @After
    fun tearDown() {
        AlarmRuntimeState.clear(context, ALARM_ID)
    }

    /** A backup holding one plain 6:30 alarm and nothing else. */
    private fun backupFile(): Uri {
        val backup = BackupData(
            alarms = listOf(Alarm(id = 5L, hour = 6, minute = 30, isEnabled = true).toAlarmBackup()),
            settings = null
        )
        val file = File(context.cacheDir, "snoozed-restore.json").apply {
            writeText(Moshi.Builder().build().adapter(BackupData::class.java).toJson(backup))
        }
        return Uri.fromFile(file)
    }

    @Test
    fun `replacing every alarm waits while one is snoozed and needs its challenge`() = runTest {
        val result = BackupManager(context, repository, preferencesManager, scheduler)
            .importFromUri(backupFile(), BackupImportOptions(mode = BackupImportMode.Replace))

        assertTrue(result.isFailure)
        verify(exactly = 0) { scheduler.cancel(any(), any()) }
        coVerify(exactly = 0) { repository.deleteById(any()) }
        coVerify(exactly = 0) { repository.save(any()) }
        coVerify(exactly = 0) { preferencesManager.update(any()) }
    }

    @Test
    fun `adding a backup's alarms still works while one is snoozed`() = runTest {
        val result = BackupManager(context, repository, preferencesManager, scheduler)
            .importFromUri(backupFile(), BackupImportOptions(mode = BackupImportMode.Append))

        assertTrue(result.isSuccess)
        verify(exactly = 0) { scheduler.cancel(ALARM_ID, any()) }
    }

    private companion object {
        const val ALARM_ID = 467L
    }
}
