package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm

/** Where the phone was, how far off that may be, and how long ago it was measured. */
data class PlaceFix(
    val latitude: Double,
    val longitude: Double,
    /** Null when the phone can't say. */
    val accuracyMeters: Float?,
    val ageMillis: Long
)

/**
 * "Don't ring at a saved place".
 *
 * A ring that's wrongly left out costs far more than one ring too many, so the
 * check only ever takes a ring away on a fresh fix whose whole circle of error
 * lies inside the place. No permission, no fix, an old one or a vague one all
 * leave the alarm as it is. The ring itself never waits for the check.
 */
object SkipPlacePolicy {
    const val DEFAULT_RADIUS_METERS = 200

    /** Fixes taken indoors are rarely better than 50 m, so a smaller place could never be confirmed. */
    const val MIN_RADIUS_METERS = 100
    val RADIUS_CHOICES = listOf(100, 200, 300, 500, 1_000, 2_000)

    /** Time for the fix, and to undo a skip, before anything of the alarm starts. */
    const val CHECK_LEAD_MILLIS = 3 * 60_000L

    /** Closer to the ring than this, the alarm just rings. */
    const val LATEST_CHECK_MILLIS = 60_000L
    const val LATEST_SKIP_MILLIS = 15_000L
    const val MAX_FIX_AGE_MILLIS = 5 * 60_000L

    enum class Verdict { INSIDE, OUTSIDE, UNSURE }

    fun coerceRadius(meters: Int): Int =
        meters.coerceIn(MIN_RADIUS_METERS, LocationDismissPolicy.MAX_RADIUS_METERS)

    fun hasPlace(alarm: Alarm): Boolean =
        LocationDismissPolicy.hasTarget(alarm.skipPlaceLat, alarm.skipPlaceLng)

    fun isActive(alarm: Alarm): Boolean = alarm.skipPlaceEnabled && hasPlace(alarm)

    /** The lamps and the light-sleep window start before the ring, so the check comes before them. */
    fun leadMillis(
        hueEnabled: Boolean,
        huePreWakeMinutes: Int,
        smartAlarmEnabled: Boolean,
        smartAlarmWindowMinutes: Int
    ): Long {
        val lamps = if (hueEnabled) huePreWakeMinutes else 0
        val lightSleep = if (smartAlarmEnabled) smartAlarmWindowMinutes else 0
        return CHECK_LEAD_MILLIS + maxOf(lamps, lightSleep, 0) * 60_000L
    }

    /** When to look, or null when the ring is too close to look first. */
    fun checkAt(alarm: Alarm, ringAt: Long, now: Long): Long? {
        if (ringAt - now < LATEST_CHECK_MILLIS) return null
        val lead = leadMillis(
            hueEnabled = alarm.hueEnabled,
            huePreWakeMinutes = alarm.huePreWakeMinutes,
            smartAlarmEnabled = alarm.smartAlarmEnabled,
            smartAlarmWindowMinutes = alarm.smartAlarmWindowMinutes
        )
        return maxOf(ringAt - lead, now)
    }

    /** The alarm is still set for the ring the check was made for. */
    fun stillDue(alarm: Alarm, ringAt: Long, now: Long): Boolean =
        alarm.isEnabled && isActive(alarm) && alarm.nextTriggerTime == ringAt &&
            ringAt - now >= LATEST_SKIP_MILLIS

    fun verdict(alarm: Alarm, fix: PlaceFix): Verdict {
        val accuracy = fix.accuracyMeters ?: return Verdict.UNSURE
        if (accuracy.isNaN() || accuracy <= 0f || fix.ageMillis !in 0L..MAX_FIX_AGE_MILLIS) return Verdict.UNSURE
        val check = LocationDismissPolicy.check(
            targetLatitude = alarm.skipPlaceLat,
            targetLongitude = alarm.skipPlaceLng,
            radiusMeters = coerceRadius(alarm.skipPlaceRadius),
            currentLatitude = fix.latitude,
            currentLongitude = fix.longitude
        ) ?: return Verdict.UNSURE
        return when {
            check.distanceMeters + accuracy <= check.radiusMeters -> Verdict.INSIDE
            check.distanceMeters - accuracy > check.radiusMeters -> Verdict.OUTSIDE
            else -> Verdict.UNSURE
        }
    }
}
