package com.sysadmindoc.alarmclock.data.backup

import com.squareup.moshi.Moshi
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.share.AlarmShareCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

/**
 * Backup-import resilience: [AlarmBackup.toAlarmOrNull] must tolerate malformed
 * or out-of-range data from an old/edited/corrupt backup file and never produce
 * an invalid alarm (it sanitizes) or crash the whole import (it returns null on
 * a hard failure so the per-alarm loop can skip it).
 */
class AlarmBackupMappersTest {

    /**
     * The backup-sound safety net is armed for a new alarm, but a backup that
     * predates the field must not gain a behaviour its author never chose, so
     * [AlarmBackup] keeps the old default and the mapper carries it through.
     */
    @Test
    fun backupSoundIsOnForANewAlarmAndOffForAPreFieldBackup() {
        assertTrue(Alarm(id = 1L, hour = 7, minute = 0).backupSoundEnabled)

        // Only the fields every backup version carries, so the rest take the
        // defaults Moshi applies to a file written before they existed.
        val preFieldBackup = AlarmBackup(
            id = 2L,
            hour = 7,
            minute = 0,
            label = "",
            isEnabled = true,
            repeatDays = emptyList(),
            ringtoneUri = "",
            vibrationEnabled = true,
            vibrationIntensity = 2,
            volume = 80,
            overrideSystemVolume = false,
            gradualVolumeSeconds = 0,
            snoozeDurationMinutes = 10,
            maxSnoozeCount = 3,
            showOnLockScreen = true,
            challengeType = "NONE"
        )
        val restored = preFieldBackup.toAlarmOrNull()

        assertNotNull(restored)
        assertEquals(false, requireNotNull(restored).backupSoundEnabled)
    }

    @Test
    fun anExplicitBackupSoundChoiceSurvivesTheRoundTrip() {
        val off = Alarm(id = 3L, hour = 7, minute = 0, backupSoundEnabled = false)
            .toAlarmBackup()
            .toAlarmOrNull()
        assertEquals(false, requireNotNull(off).backupSoundEnabled)

        val on = Alarm(id = 4L, hour = 7, minute = 0, backupSoundEnabled = true)
            .toAlarmBackup()
            .toAlarmOrNull()
        assertEquals(true, requireNotNull(on).backupSoundEnabled)
    }

    @Test
    fun roundTripPreservesCoreFields() {
        val alarm = Alarm(
            id = 5L,
            hour = 7,
            minute = 30,
            label = "Work",
            repeatDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
            challengeType = "MATH_EASY",
            volume = 80,
            firingBackgroundImageEnabled = true,
            firingBackgroundImageUri = "content://media/backgrounds/wake.jpg",
            firingBackgroundBlurEnabled = false,
            sortOrder = 4_000,
            shiftPattern = "DUPONT",
            shiftPatternStartDate = "2026-07-06",
            timezonePolicy = Alarm.TIMEZONE_POLICY_FIXED,
            fixedTimezoneId = "America/New_York"
        ).sanitized()

        val restored = alarm.toAlarmBackup().toAlarmOrNull()

        assertNotNull(restored)
        requireNotNull(restored)
        assertEquals(7, restored.hour)
        assertEquals(30, restored.minute)
        assertEquals("Work", restored.label)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), restored.repeatDays)
        assertEquals("MATH_EASY", restored.challengeType)
        assertEquals(80, restored.volume)
        assertEquals(true, restored.firingBackgroundImageEnabled)
        assertEquals("content://media/backgrounds/wake.jpg", restored.firingBackgroundImageUri)
        assertEquals(false, restored.firingBackgroundBlurEnabled)
        assertEquals(4_000, restored.sortOrder)
        assertEquals("DUPONT", restored.shiftPattern)
        assertEquals("2026-07-06", restored.shiftPatternStartDate)
        assertEquals(Alarm.TIMEZONE_POLICY_FIXED, restored.timezonePolicy)
        assertEquals("America/New_York", restored.fixedTimezoneId)
    }

    @Test
    fun aCustomCycleSurvivesARoundTrip() {
        val alarm = Alarm(
            id = 6L, hour = 7, minute = 0, shiftPattern = "CYCLE:2-2-3", shiftPatternStartDate = "2026-12-28"
        ).sanitized()

        val restored = requireNotNull(alarm.toAlarmBackup().toAlarmOrNull())

        assertEquals("CYCLE:2-2-3", restored.shiftPattern)
        assertEquals("2026-12-28", restored.shiftPatternStartDate)
    }

    @Test
    fun aLongTagListSurvivesBackupAndShareRoundTrips() {
        // Longer than the old 128 character cap on the field, which cut lists short.
        val tags = (1..6).joinToString("\n") { "04:A2:3B:1C:5D:80:0$it\tRoom number $it" }
        val alarm = Alarm(id = 6L, hour = 7, minute = 0, challengeType = "NFC_SCAN", nfcTagId = tags)
        val expected = (1..6).joinToString("\n") { "04a23b1c5d800$it\tRoom number $it" }

        val restored = requireNotNull(alarm.toAlarmBackup().toAlarmOrNull())
        assertEquals(expected, restored.nfcTagId)

        val token = AlarmShareCodec.createDeepLink(alarm).substringAfter("${AlarmShareCodec.DATA_PARAM}=")
        val shared = AlarmShareCodec.decodeToken(token).getOrThrow()
        assertEquals(expected, shared.nfcTagId)
    }

    @Test
    fun malformedRepeatDaysAreDroppedCaseInsensitively() {
        val backup = Alarm(id = 1L, hour = 6, minute = 0).toAlarmBackup()
            .copy(repeatDays = listOf("MONDAY", "FUNDAY", " tuesday ", "", "WEDNESDAY"))

        val restored = backup.toAlarmOrNull()

        assertNotNull(restored)
        requireNotNull(restored)
        assertEquals(
            setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY),
            restored.repeatDays
        )
    }

    @Test
    fun outOfRangeAndInvalidValuesAreSanitized() {
        val backup = Alarm(id = 2L, hour = 6, minute = 0).toAlarmBackup().copy(
            hour = 99,
            minute = -5,
            volume = 250,
            challengeType = "BOGUS_CHALLENGE",
            vibrationPattern = "weird"
        )

        val restored = backup.toAlarmOrNull()

        assertNotNull(restored)
        requireNotNull(restored)
        assertEquals(23, restored.hour)
        assertEquals(0, restored.minute)
        assertEquals(100, restored.volume)
        assertEquals("NONE", restored.challengeType)
        assertEquals("default", restored.vibrationPattern)
    }

    @Test
    fun emptyRepeatDaysYieldsOneShotAlarm() {
        val backup = Alarm(id = 3L, hour = 8, minute = 15).toAlarmBackup()
            .copy(repeatDays = emptyList())

        val restored = backup.toAlarmOrNull()

        assertNotNull(restored)
        requireNotNull(restored)
        assertTrue(restored.repeatDays.isEmpty())
    }

    @Test
    fun invalidChallengeChainEntriesAreFilteredOut() {
        val backup = Alarm(id = 4L, hour = 9, minute = 0).toAlarmBackup()
            .copy(challengeChain = "MATH_EASY,NONE,GARBAGE,SHAKE")

        val restored = backup.toAlarmOrNull()

        assertNotNull(restored)
        requireNotNull(restored)
        // sanitized() keeps only known challenge types and drops NONE.
        assertEquals("MATH_EASY,SHAKE", restored.challengeChain)
    }

    @Test
    fun invalidFixedTimezoneFallsBackToLocalOnImport() {
        val backup = Alarm(hour = 7, minute = 0).toAlarmBackup().copy(
            timezonePolicy = Alarm.TIMEZONE_POLICY_FIXED,
            fixedTimezoneId = "Invalid/Zone"
        )

        val restored = requireNotNull(backup.toAlarmOrNull())

        assertEquals(Alarm.TIMEZONE_POLICY_LOCAL, restored.timezonePolicy)
        assertEquals("", restored.fixedTimezoneId)
    }

    @Test
    fun calendarTagRepeatCountAndSnoozeSwitchSurviveTheRoundTrip() {
        val restored = Alarm(
            hour = 7,
            minute = 0,
            skipCalendarTag = "#holiday",
            challengeRepeatCount = 3,
            snoozeEnabled = false
        ).toAlarmBackup().toAlarmOrNull()

        requireNotNull(restored)
        assertEquals("#holiday", restored.skipCalendarTag)
        assertEquals(3, restored.challengeRepeatCount)
        assertEquals(false, restored.snoozeEnabled)
    }

    @Test
    fun aPreVersionTwentyBackupKeepsSnoozeOnWithOneRoundAndNoTag() {
        val restored = AlarmBackup(
            id = 5L,
            hour = 7,
            minute = 0,
            label = "",
            isEnabled = true,
            repeatDays = emptyList(),
            ringtoneUri = "",
            vibrationEnabled = true,
            vibrationIntensity = 2,
            volume = 80,
            overrideSystemVolume = false,
            gradualVolumeSeconds = 0,
            snoozeDurationMinutes = 10,
            maxSnoozeCount = 3,
            showOnLockScreen = true,
            challengeType = "NONE"
        ).toAlarmOrNull()

        requireNotNull(restored)
        assertEquals("", restored.skipCalendarTag)
        assertEquals(1, restored.challengeRepeatCount)
        assertEquals(true, restored.snoozeEnabled)
    }

    @Test
    fun outOfRangeRepeatCountAndOverlongTagAreClampedOnImport() {
        val backup = Alarm(hour = 7, minute = 0).toAlarmBackup().copy(
            skipCalendarTag = "  " + "x".repeat(200) + "  ",
            challengeRepeatCount = 99
        )

        val restored = requireNotNull(backup.toAlarmOrNull())

        assertEquals(Alarm.MAX_CALENDAR_TAG_CHARS, restored.skipCalendarTag.length)
        assertEquals(Alarm.MAX_CHALLENGE_REPEAT_COUNT, restored.challengeRepeatCount)
        assertEquals(
            1,
            requireNotNull(backup.copy(challengeRepeatCount = 0).toAlarmOrNull()).challengeRepeatCount
        )
    }

    @Test
    fun monthlyRepeatItsRemindersLongSnoozeAndOpenLinkSurviveTheRoundTrip() {
        val restored = Alarm(
            hour = 9,
            minute = 0,
            monthlyDay = Alarm.MONTHLY_LAST_DAY,
            monthlyNoticeDays = 7,
            monthlyHeadsUpDays = 1,
            snoozeDurationMinutes = 1_440,
            challengeType = "BARCODE_SCAN",
            barcodeValue = "https://example.com/pay",
            barcodeOpenLink = true
        ).toAlarmBackup().toAlarmOrNull()

        requireNotNull(restored)
        assertEquals(Alarm.MONTHLY_LAST_DAY, restored.monthlyDay)
        assertEquals(7, restored.monthlyNoticeDays)
        assertEquals(1, restored.monthlyHeadsUpDays)
        assertEquals(1_440, restored.snoozeDurationMinutes)
        assertEquals(true, restored.barcodeOpenLink)
    }

    @Test
    fun aVersionTwentyFileImportsWithMonthlyRemindersAndOpenLinkOff() {
        // Written by a v20 build: none of the v21 keys exist yet.
        val json = """
            {"id":6,"hour":7,"minute":15,"label":"Rent","isEnabled":true,
             "repeatDays":["MONDAY"],"ringtoneUri":"","vibrationEnabled":true,
             "vibrationIntensity":2,"volume":80,"overrideSystemVolume":false,
             "gradualVolumeSeconds":0,"snoozeDurationMinutes":10,"maxSnoozeCount":3,
             "showOnLockScreen":true,"challengeType":"BARCODE_SCAN",
             "barcodeValue":"https://example.com","snoozeEnabled":true}
        """.trimIndent()
        val backup = Moshi.Builder().build().adapter(AlarmBackup::class.java).fromJson(json)

        val restored = requireNotNull(requireNotNull(backup).toAlarmOrNull())

        assertEquals(0, restored.monthlyDay)
        assertEquals(0, restored.monthlyNoticeDays)
        assertEquals(0, restored.monthlyHeadsUpDays)
        assertEquals(false, restored.barcodeOpenLink)
        assertEquals(setOf(DayOfWeek.MONDAY), restored.repeatDays)
    }

    // #80: the challenge sizes chosen per alarm travel with a backup.
    @Test
    fun challengeSizesSurviveTheRoundTrip() {
        val restored = Alarm(
            hour = 6,
            minute = 45,
            challengeType = "MEMORY_PATTERN",
            memoryGridSize = 5,
            memoryPatternLength = 8,
            simonSequenceLength = 9,
            emojiPairs = 10
        ).toAlarmBackup().toAlarmOrNull()

        requireNotNull(restored)
        assertEquals(5, restored.memoryGridSize)
        assertEquals(8, restored.memoryPatternLength)
        assertEquals(9, restored.simonSequenceLength)
        assertEquals(10, restored.emojiPairs)
    }

    // #80: a file from before the sizes existed keeps the sizes those
    // challenges always had.
    @Test
    fun aVersionTwentyOneFileImportsWithTheOriginalChallengeSizes() {
        val json = """
            {"id":8,"hour":6,"minute":0,"label":"Gym","isEnabled":true,
             "repeatDays":[],"ringtoneUri":"","vibrationEnabled":true,
             "vibrationIntensity":2,"volume":80,"overrideSystemVolume":false,
             "gradualVolumeSeconds":0,"snoozeDurationMinutes":10,"maxSnoozeCount":3,
             "showOnLockScreen":true,"challengeType":"EMOJI_MEMORY","monthlyDay":0}
        """.trimIndent()
        val backup = Moshi.Builder().build().adapter(AlarmBackup::class.java).fromJson(json)

        val restored = requireNotNull(requireNotNull(backup).toAlarmOrNull())

        assertEquals(3, restored.memoryGridSize)
        assertEquals(4, restored.memoryPatternLength)
        assertEquals(0, restored.simonSequenceLength)
        assertEquals(8, restored.emojiPairs)
    }

    // #80: an edited or corrupt file can't ask for a grid the screen can't
    // hold, or a pattern longer than its grid has tiles.
    @Test
    fun outOfRangeChallengeSizesAreClampedOnImport() {
        val restored = Alarm(
            hour = 6,
            minute = 0,
            memoryGridSize = 3,
            memoryPatternLength = 40,
            simonSequenceLength = 1,
            emojiPairs = 99
        ).toAlarmBackup().toAlarmOrNull()

        requireNotNull(restored)
        assertEquals(3, restored.memoryGridSize)
        assertEquals(9, restored.memoryPatternLength)
        assertEquals(Alarm.MIN_SIMON_LENGTH, restored.simonSequenceLength)
        assertEquals(Alarm.MAX_EMOJI_PAIRS, restored.emojiPairs)
    }
}
