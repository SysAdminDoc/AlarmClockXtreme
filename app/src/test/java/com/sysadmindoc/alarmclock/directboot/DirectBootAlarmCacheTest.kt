package com.sysadmindoc.alarmclock.directboot

import android.app.PendingIntent
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Direct Boot fallback cache invariants. This cache is the only thing that can
 * re-arm an alarm before first unlock after a reboot, so its "keep the earliest
 * upcoming alarm" and one-shot fired-marker logic must hold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = android.app.Application::class)
class DirectBootAlarmCacheTest {

    private lateinit var context: Context
    private val now = 1_700_000_000_000L

    private fun alarm(id: Long, repeating: Boolean = false) = Alarm(
        id = id,
        hour = 7,
        minute = 0,
        repeatDays = if (repeating) setOf(java.time.DayOfWeek.MONDAY) else emptySet()
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DirectBootAlarmCache.clear(context)
    }

    @Test
    fun saveIfEarlierWritesAndReadsBackOnEmptyCache() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now)

        val snapshot = DirectBootAlarmCache.read(context)
        assertEquals(1L, snapshot?.alarmId)
        assertEquals(now + 600_000L, snapshot?.triggerTime)
        // Labels are never persisted to device-protected storage for privacy.
        assertEquals("", snapshot?.label)
    }

    @Test
    fun pastTriggerTimeAndInvalidIdAreIgnored() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now - 1_000L, now)
        assertNull(DirectBootAlarmCache.read(context))

        DirectBootAlarmCache.saveIfEarlier(context, alarm(0L), now + 600_000L, now)
        assertNull(DirectBootAlarmCache.read(context))
    }

    @Test
    fun keepsEarliestAcrossDifferentAlarms() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now)
        // A later, different alarm must not displace the earlier cached one.
        DirectBootAlarmCache.saveIfEarlier(context, alarm(2L), now + 1_200_000L, now)
        assertEquals(1L, DirectBootAlarmCache.read(context)?.alarmId)

        // An earlier, different alarm replaces it.
        DirectBootAlarmCache.saveIfEarlier(context, alarm(3L), now + 300_000L, now)
        val snapshot = DirectBootAlarmCache.read(context)
        assertEquals(3L, snapshot?.alarmId)
        assertEquals(now + 300_000L, snapshot?.triggerTime)
    }

    @Test
    fun sameAlarmIdRefreshesEvenIfLater() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now)
        // The same alarm rescheduled to a later time should refresh the cache.
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 1_800_000L, now)
        assertEquals(now + 1_800_000L, DirectBootAlarmCache.read(context)?.triggerTime)
    }

    @Test
    fun saveIfEarlierReportsOnlyWhenTheCachedAlarmMovesLater() {
        assertFalse(DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now))
        assertFalse("an earlier time for itself", DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 300_000L, now))
        assertFalse("a later, different alarm", DirectBootAlarmCache.saveIfEarlier(context, alarm(2L), now + 900_000L, now))
        assertTrue(DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 1_800_000L, now))
    }

    @Test
    fun offerIfEarlierNeverMovesTheCachedAlarmLater() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now)

        // A refill holding a stale, later read of the same alarm leaves it alone.
        DirectBootAlarmCache.offerIfEarlier(context, alarm(1L), now + 1_800_000L, now)
        assertEquals(now + 600_000L, DirectBootAlarmCache.read(context)?.triggerTime)
        DirectBootAlarmCache.offerIfEarlier(context, alarm(2L), now + 900_000L, now)
        assertEquals(1L, DirectBootAlarmCache.read(context)?.alarmId)

        DirectBootAlarmCache.offerIfEarlier(context, alarm(2L), now + 300_000L, now)
        assertEquals(2L, DirectBootAlarmCache.read(context)?.alarmId)

        DirectBootAlarmCache.clear(context)
        DirectBootAlarmCache.offerIfEarlier(context, alarm(3L), now + 900_000L, now)
        assertEquals(3L, DirectBootAlarmCache.read(context)?.alarmId)
    }

    @Test
    fun removeIfMatchesSaysWhetherItEmptiedTheCache() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now)
        assertFalse(DirectBootAlarmCache.removeIfMatches(context, 2L))
        assertEquals(1L, DirectBootAlarmCache.read(context)?.alarmId)
        assertTrue(DirectBootAlarmCache.removeIfMatches(context, 1L))
        assertNull(DirectBootAlarmCache.read(context))
    }

    @Test
    fun fixedTimezoneMetadataSurvivesDeviceProtectedCacheRoundTrip() {
        val fixed = alarm(4L).copy(
            timezonePolicy = Alarm.TIMEZONE_POLICY_FIXED,
            fixedTimezoneId = "Australia/Sydney"
        )

        DirectBootAlarmCache.saveIfEarlier(context, fixed, now + 600_000L, now)

        val snapshot = requireNotNull(DirectBootAlarmCache.read(context))
        assertEquals(Alarm.TIMEZONE_POLICY_FIXED, snapshot.timezonePolicy)
        assertEquals("Australia/Sydney", snapshot.fixedTimezoneId)
    }

    @Test
    fun clearRemovesCachedAlarm() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now)
        DirectBootAlarmCache.clear(context)
        assertNull(DirectBootAlarmCache.read(context))
    }

    @Test
    fun clearCancelsTheFallbackArmedAtLockedBoot() {
        DirectBootAlarmCache.saveIfEarlier(context, alarm(1L), now + 600_000L, now)
        assertTrue(DirectBootAlarmCache.scheduleCachedAlarm(context, now))
        assertTrue(fallbackArmed(1L))

        DirectBootAlarmCache.clear(context)

        assertFalse(fallbackArmed(1L))
    }

    private fun fallbackArmed(alarmId: Long): Boolean = DirectBootAlarmReceiver.pendingIntent(
        context = context.applicationContext.createDeviceProtectedStorageContext(),
        snapshot = DirectBootAlarmSnapshot(
            alarmId = alarmId,
            triggerTime = 1L,
            label = "",
            timeLabel = "",
            playDefaultSound = true,
            vibrationEnabled = true,
            updatedAt = 0L
        ),
        flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
    ) != null

    @Test
    fun firedOneShotMarkerIsConsumedOnceForOneShotAlarms() {
        DirectBootAlarmCache.recordFired(context, alarmId = 9L, triggerTime = now - 1_000L, firedAt = now)

        // First consume succeeds for a matching one-shot alarm fired in the past.
        assertTrue(DirectBootAlarmCache.consumeFiredOneShotMarker(context, alarm(9L), now))
        // Marker is cleared, so a second consume fails.
        assertFalse(DirectBootAlarmCache.consumeFiredOneShotMarker(context, alarm(9L), now))
    }

    @Test
    fun firedMarkerIsIgnoredForRepeatingAlarmsAndMismatches() {
        DirectBootAlarmCache.recordFired(context, alarmId = 9L, triggerTime = now - 1_000L, firedAt = now)

        // Repeating alarms never consume the one-shot marker.
        assertFalse(DirectBootAlarmCache.consumeFiredOneShotMarker(context, alarm(9L, repeating = true), now))
        // A different alarm id does not match.
        assertFalse(DirectBootAlarmCache.consumeFiredOneShotMarker(context, alarm(8L), now))
    }

    @Test
    fun futureFiredTriggerIsNotConsumed() {
        // A fired marker whose trigger is in the future is stale/invalid and must not consume.
        DirectBootAlarmCache.recordFired(context, alarmId = 9L, triggerTime = now + 60_000L, firedAt = now)
        assertFalse(DirectBootAlarmCache.consumeFiredOneShotMarker(context, alarm(9L), now))
    }

    @Test
    fun pendingFiredIncidentPeeksWithEndTimeAndClearsOnlyOnMatchingRecord() {
        DirectBootAlarmCache.recordFired(context, alarmId = 14L, triggerTime = now - 5_000L, firedAt = now - 4_000L)
        DirectBootAlarmCache.recordFiredEnded(context, alarmId = 14L, endedAt = now - 1_000L, autoStopped = false)

        val firstPeek = requireNotNull(DirectBootAlarmCache.peekPendingFiredIncident(context))
        assertEquals(14L, firstPeek.alarmId)
        assertEquals(now - 4_000L, firstPeek.firedAt)
        assertEquals(now - 1_000L, firstPeek.endedAt)
        assertFalse(firstPeek.autoStopped)

        // Peeking does not clear (so a failed DB write retries on next startup).
        assertEquals(firstPeek, DirectBootAlarmCache.peekPendingFiredIncident(context))

        // Clearing with mismatched firedAt leaves it untouched.
        DirectBootAlarmCache.clearPendingFiredIncident(context, alarmId = 14L, firedAt = now)
        assertEquals(firstPeek, DirectBootAlarmCache.peekPendingFiredIncident(context))

        // Clearing with matching alarmId + firedAt removes it.
        DirectBootAlarmCache.clearPendingFiredIncident(context, alarmId = 14L, firedAt = now - 4_000L)
        assertNull(DirectBootAlarmCache.peekPendingFiredIncident(context))
    }
}
