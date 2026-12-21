package com.sysadmindoc.alarmclock.data.backup

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.reflect.full.primaryConstructor

/**
 * Keeps the stamped backup version honest.
 *
 * Exports were stamped `version = 17` while the format kept gaining fields and
 * changing what it applies on import, so a reader could not tell one v17 file
 * from another. Field counts are recorded here on purpose: adding, removing or
 * repurposing a field breaks this test, and the only way to fix it is to bump
 * the version alongside the count.
 */
class BackupVersionStampTest {

    private companion object {
        /** Bump with [BackupData.version] whenever these change. */
        // 83 alarm fields since v23 added pausedUntilMillis. v22 added
        // memoryGridSize, memoryPatternLength,
        // simonSequenceLength and emojiPairs (v21 added monthlyDay,
        // monthlyNoticeDays, monthlyHeadsUpDays and barcodeOpenLink); 82 settings since v20 added
        // the next-alarm lead time, only-my-phrases, the DIRIGERA hub address
        // and lights, and the update check; 91 since v21 added the alarm volume
        // lock, the next-alarm notification switch, bedtime from the next alarm,
        // the template for new alarms, the saved tags and codes, and the top
        // brightness and end color of the sunrise on Hue and on DIRIGERA lamps;
        // 92 since v22 added the ringing screen's snooze choices; 93 with the
        // live countdown length; 94 with pocket guard (ignoreTapsWhileCovered);
        // 95 with autoSnoozeOnTimeout (v24).
        const val ALARM_BACKUP_FIELDS = 83
        const val SETTINGS_BACKUP_FIELDS = 95
    }

    @Test
    fun `exports are stamped with the newest version this build understands`() {
        assertEquals(
            "A build must never write a backup it would refuse to read",
            BackupManager.MAX_SUPPORTED_BACKUP_VERSION,
            BackupData(alarms = emptyList(), settings = null).version
        )
    }

    @Test
    fun `the alarm payload has not changed without a version bump`() {
        assertEquals(
            "AlarmBackup changed shape. Bump BackupData.version and " +
                "MAX_SUPPORTED_BACKUP_VERSION together, then update this count.",
            ALARM_BACKUP_FIELDS,
            AlarmBackup::class.primaryConstructor!!.parameters.size
        )
    }

    @Test
    fun `the settings payload has not changed without a version bump`() {
        assertEquals(
            "SettingsBackup changed shape. Bump BackupData.version and " +
                "MAX_SUPPORTED_BACKUP_VERSION together, then update this count.",
            SETTINGS_BACKUP_FIELDS,
            SettingsBackup::class.primaryConstructor!!.parameters.size
        )
    }
}
