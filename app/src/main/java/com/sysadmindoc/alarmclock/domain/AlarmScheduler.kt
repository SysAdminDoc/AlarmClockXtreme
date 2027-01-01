package com.sysadmindoc.alarmclock.domain

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.AppSettings
import com.sysadmindoc.alarmclock.data.preferences.isPaused
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.CalendarRepository
import com.sysadmindoc.alarmclock.data.repository.HolidayRepository
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.receiver.AlarmReceiver
import com.sysadmindoc.alarmclock.receiver.MonthlyReminderReceiver
import com.sysadmindoc.alarmclock.receiver.SnoozeCountdownReceiver
import com.sysadmindoc.alarmclock.receiver.WakeConfirmReceiver
import com.sysadmindoc.alarmclock.receiver.SkipPlaceReceiver
import com.sysadmindoc.alarmclock.receiver.SunriseStartReceiver
import com.sysadmindoc.alarmclock.service.BedtimeZenRuleManager
import com.sysadmindoc.alarmclock.service.SmartAlarmService
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.widget.WidgetUpdater
import com.sysadmindoc.alarmclock.worker.FireWatchdogPolicy
import com.sysadmindoc.alarmclock.worker.CalendarAutoAlarmWorker
import com.sysadmindoc.alarmclock.worker.CalendarSkipWatchWorker
import com.sysadmindoc.alarmclock.worker.FireWatchdogWorker
import com.sysadmindoc.alarmclock.worker.GuardianCountdown
import com.sysadmindoc.alarmclock.worker.HueSunriseNotifications
import com.sysadmindoc.alarmclock.worker.HueSunriseWorker
import com.sysadmindoc.alarmclock.worker.WeatherPrefetchWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class AlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AlarmRepository,
    private val calculator: NextAlarmCalculator,
    private val preferencesManager: com.sysadmindoc.alarmclock.data.preferences.PreferencesManager,
    private val holidayRepository: HolidayRepository,
    private val alarmIncidentRepository: AlarmIncidentRepository,
    private val weatherRepository: com.sysadmindoc.alarmclock.data.repository.WeatherRepository,
    private val calendarRepository: CalendarRepository
) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    // One arm at a time per alarm. Each reads the live arm, stores its own
    // time, then arms, and a failed one puts back the time it read. Two that
    // overlap could put a stale time back onto the arm the other just set.
    private val armLocks = ConcurrentHashMap<Long, Mutex>()

    // Refills run one at a time so an older database read can't land after a newer one.
    private val directBootRefillLock = Mutex()
    private val directBootRefillScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            // Best effort: the next full reschedule rebuilds the cache anyway.
            android.util.Log.e("AlarmScheduler", "Direct Boot cache refill failed", e)
        }
    )

    /** The refill started by the last cancel, so tests can wait for it. */
    @androidx.annotation.VisibleForTesting
    internal var pendingDirectBootRefill: Job? = null

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_ALARM_FIRE_ID = "alarm_fire_id"
        const val EXTRA_SCHEDULED_AT = "scheduled_at"
        private const val ACTION_ALARM_FIRE = "com.sysadmindoc.alarmclock.ALARM_FIRE"
        private const val ACTION_RING_AFTER_RESTART = "com.sysadmindoc.alarmclock.RING_AFTER_RESTART"
        // The countdown stores the end it was given and the scheduler may
        // nudge a snooze to at least a second out, so match loosely.
        private const val SNOOZE_COUNTDOWN_MATCH_MILLIS = 2_000L

        // Well past any move of one day's sunrise, well short of the next day's.
        private const val SOLAR_SKIP_MARGIN_MS = 12 * 60 * 60_000L

        private val SNOW_ICE_CODES = setOf(56, 57, 66, 67, 71, 73, 75, 77, 85, 86)
        fun isSnowOrIceCode(code: Int): Boolean = code in SNOW_ICE_CODES
    }

    /**
     * Schedule an alarm using setAlarmClock() for maximum reliability.
     * Checks vacation mode and holiday skip before scheduling.
     * Also starts SmartAlarmService window and enqueues HueSunriseWorker if enabled.
     *
     * @param notBeforeMillis Floor for the computed occurrence. Used after a
     * fire/dismiss/skip of a known occurrence so the recomputed trigger can
     * never land back on that same occurrence — a smart-wake early fire
     * dismissed at 06:45 for a 07:00 repeating alarm would otherwise
     * recompute "next" as today's still-future 07:00 and ring again.
     */
    suspend fun schedule(
        alarm: Alarm,
        requestWidgetUpdate: Boolean = true,
        notBeforeMillis: Long = 0L,
        scheduleReasonCode: String? = null,
        allowWeatherLeadReason: Boolean = false
    ) {
        val sanitizedAlarm = alarm.sanitized()
        CalendarSkipMarks.clear(context, sanitizedAlarm.id)
        HolidaySkipMarks.clear(context, sanitizedAlarm.id)
        if (!sanitizedAlarm.isEnabled) {
            cancel(sanitizedAlarm.id)
            return
        }
        // Saving it in the editor comes through here, and moving the snoozed
        // ring to the new time would end it without the challenge. The new
        // time takes over once the challenge is solved.
        val snoozedUntil = AlarmRuntimeState.snoozedUntil(context, sanitizedAlarm.id)
        if (snoozedUntil > System.currentTimeMillis() &&
            SnoozedAlarmLock.isLocked(context, sanitizedAlarm) &&
            !isRinging(sanitizedAlarm.id)
        ) {
            if (!canScheduleExactAlarms()) {
                scheduleSnoozeAt(sanitizedAlarm, snoozedUntil)
            } else {
                scheduleAt(sanitizedAlarm, snoozedUntil, requestWidgetUpdate)
            }
            return
        }
        endSnoozeUnlessRinging(sanitizedAlarm.id)

        if (!canScheduleExactAlarms()) {
            disarm(sanitizedAlarm.id)
            repository.updateNextTrigger(sanitizedAlarm.id, 0)
            requestWidgetUpdateIfNeeded(requestWidgetUpdate)
            return
        }

        // "Pause alarms for N days" and the alarm's own "pause until a date"
        // arm the first ring after the pause instead of taking the alarm off
        // AlarmManager. Nothing runs when a pause runs out, so a disarmed
        // alarm stayed silent until the next reboot or settings change. Armed
        // past the pause, it comes back by itself and a reboot keeps it there.
        val currentSettings = preferencesManager.getCurrentSettings()
        val oneOffAhead = settledOneOff(sanitizedAlarm, notBeforeMillis)
        val withoutPause = maxOf(notBeforeMillis, skippedThrough(sanitizedAlarm))
        val floor = maxOf(withoutPause, pauseEnd(currentSettings, sanitizedAlarm))
        val oneOff = oneOffAhead?.takeUnless { isRuledOut(it, sanitizedAlarm, floor, currentSettings) }

        var triggerTime = if (floor > System.currentTimeMillis()) {
            calculator.calculate(
                sanitizedAlarm,
                Instant.ofEpochMilli(floor).atZone(ZoneId.systemDefault())
            )
        } else {
            calculator.calculate(sanitizedAlarm)
        }
        if (oneOff != null && oneOff.goesBefore(triggerTime, sanitizedAlarm)) {
            armOneOff(sanitizedAlarm, oneOff, scheduleReasonCode, requestWidgetUpdate)
            return
        }
        if (triggerTime <= System.currentTimeMillis()) {
            disarm(sanitizedAlarm.id)
            if (sanitizedAlarm.isRecurringSchedule) {
                repository.updateNextTrigger(sanitizedAlarm.id, 0)
            } else if (!holdForPause(sanitizedAlarm, withoutPause, floor)) {
                repository.setEnabled(sanitizedAlarm.id, enabled = false, nextTrigger = 0)
                clearSwitchedOffOneShot(sanitizedAlarm.id)
                val heldUntil = HeldByPause.dueAt(context, sanitizedAlarm.id)
                HeldByPause.release(context, sanitizedAlarm.id)
                if (heldUntil > 0L) {
                    HeldByPause.postNotice(context, sanitizedAlarm, heldUntil, currentSettings)
                }
            }
            requestWidgetUpdateIfNeeded(requestWidgetUpdate)
            return
        }
        val settings = currentSettings  // already fetched for the pause-state check above

        // Vacation mode skips repeating-alarm occurrences inside the configured
        // window, then schedules the first occurrence after the window ends.
        val vacationAdjustment = VacationAlarmPolicy.adjustTrigger(
            alarm = sanitizedAlarm,
            initialTriggerTime = triggerTime,
            settings = settings,
            calculateFrom = calculator::calculate
        )
        triggerTime = vacationAdjustment.triggerTime

        // F13: Holiday auto-skip. Dates are resolved in the alarm's scheduling
        // zone: a fixed-zone alarm whose local fire time is across midnight
        // from the device zone would otherwise check the wrong calendar day.
        if (sanitizedAlarm.skipOnHolidays && settings.holidayAutoSkipEnabled) {
            val holidayZone = sanitizedAlarm.schedulingZone(ZoneId.systemDefault())
            if (!sanitizedAlarm.isRecurringSchedule) {
                // One-shot alarm: if the day is a holiday, don't fire at all.
                // Store 0, not the suppressed future trigger — a stored future
                // trigger survives reboot/app-update reschedules (which re-arm
                // any valid-looking nextTriggerTime without holiday checks)
                // and the alarm would fire on the holiday after a reboot.
                val triggerDate = Instant.ofEpochMilli(triggerTime)
                    .atZone(holidayZone).toLocalDate()
                if (holidayRepository.isHoliday(triggerDate)) {
                    disarm(sanitizedAlarm.id)
                    markHoliday(sanitizedAlarm.id, triggerTime, holidayZone)
                    repository.updateNextTrigger(sanitizedAlarm.id, 0)
                    requestWidgetUpdateIfNeeded(requestWidgetUpdate)
                    return
                }
            } else {
                var advanced = advanceTriggerPastHolidays(sanitizedAlarm, triggerTime, holidayZone)
                if (advanced != triggerTime) markHoliday(sanitizedAlarm.id, triggerTime, holidayZone)
                if (advanced != null && advanced != triggerTime) {
                    // Holiday advancement can push the occurrence inside the
                    // vacation window; re-apply vacation, then clear holidays
                    // once more from the vacation-adjusted date.
                    val revacationed = VacationAlarmPolicy.adjustTrigger(
                        alarm = sanitizedAlarm,
                        initialTriggerTime = advanced,
                        settings = settings,
                        calculateFrom = calculator::calculate
                    ).triggerTime
                    if (revacationed != advanced) {
                        advanced = advanceTriggerPastHolidays(
                            sanitizedAlarm, revacationed, holidayZone
                        )
                    }
                }
                if (advanced == null) {
                    // All candidates were holidays (corrupt data or an unusually
                    // long public-holiday run): suppress this occurrence rather
                    // than fire on a holiday. The alarm stays enabled; it
                    // reschedules once holiday data refreshes or the user re-saves.
                    disarm(sanitizedAlarm.id)
                    repository.updateNextTrigger(sanitizedAlarm.id, 0)
                    requestWidgetUpdateIfNeeded(requestWidgetUpdate)
                    return
                }
                triggerTime = advanced
            }
        }

        // Calendar tag skip, shaped like the holiday step: a one-shot alarm on
        // a tagged day stores 0, a repeating one moves to the next untagged
        // occurrence. Without calendar access the tag is ignored, so a revoked
        // permission leaves the alarm ringing instead of silently skipping.
        val calendarTag = sanitizedAlarm.skipCalendarTag
        if (CalendarSkipPolicy.isActive(calendarTag) && calendarRepository.hasReadPermission()) {
            CalendarSkipWatchWorker.watch(context)
            val calendarZone = sanitizedAlarm.schedulingZone(ZoneId.systemDefault())
            val calendarOrigin = triggerTime
            if (!sanitizedAlarm.isRecurringSchedule) {
                val triggerDate = Instant.ofEpochMilli(triggerTime)
                    .atZone(calendarZone).toLocalDate()
                if (isCalendarSkipDay(triggerDate, calendarTag, calendarZone)) {
                    disarm(sanitizedAlarm.id)
                    CalendarSkipMarks.set(context, sanitizedAlarm.id, calendarOrigin)
                    repository.updateNextTrigger(sanitizedAlarm.id, 0)
                    requestWidgetUpdateIfNeeded(requestWidgetUpdate)
                    return
                }
            } else {
                var advanced = advanceTriggerPastCalendarTag(
                    sanitizedAlarm, triggerTime, calendarTag, calendarZone
                )
                if (advanced != null && advanced != triggerTime) {
                    // The new day can fall inside the vacation window or on a
                    // holiday; settle both, then clear tagged days once more
                    // from wherever they left it.
                    var settled: Long? = VacationAlarmPolicy.adjustTrigger(
                        alarm = sanitizedAlarm,
                        initialTriggerTime = advanced,
                        settings = settings,
                        calculateFrom = calculator::calculate
                    ).triggerTime
                    if (settled != null &&
                        sanitizedAlarm.skipOnHolidays && settings.holidayAutoSkipEnabled
                    ) {
                        settled = advanceTriggerPastHolidays(sanitizedAlarm, settled, calendarZone)
                    }
                    advanced = if (settled != null && settled != advanced) {
                        advanceTriggerPastCalendarTag(
                            sanitizedAlarm, settled, calendarTag, calendarZone
                        )
                    } else {
                        settled
                    }
                }
                if (advanced == null) {
                    // A month of tagged days (or holidays) in a row: suppress
                    // rather than ring on one. A calendar change reschedules it.
                    disarm(sanitizedAlarm.id)
                    CalendarSkipMarks.set(context, sanitizedAlarm.id, calendarOrigin)
                    repository.updateNextTrigger(sanitizedAlarm.id, 0)
                    requestWidgetUpdateIfNeeded(requestWidgetUpdate)
                    return
                }
                if (advanced != calendarOrigin) {
                    CalendarSkipMarks.set(context, sanitizedAlarm.id, calendarOrigin)
                }
                triggerTime = advanced
            }
        }

        // A normal ring that stood before the changed one has moved past it.
        if (oneOff != null && oneOff.goesBefore(triggerTime, sanitizedAlarm)) {
            armOneOff(sanitizedAlarm, oneOff, scheduleReasonCode, requestWidgetUpdate)
            return
        }

        val occurrence = triggerTime
        var effectiveScheduleReason = scheduleReasonCode
        if (sanitizedAlarm.weatherEarlyMinutes > 0 && triggerTime > 0) {
            val weatherSettings = preferencesManager.getCurrentSettings()
            val lat = weatherSettings.lastKnownLatitude
            val lng = weatherSettings.lastKnownLongitude
            val haveLocation = lat != 0.0 || lng != 0.0
            // Only trust cached weather that was fetched for the current location.
            var weather = weatherRepository.getCachedWeather(
                latitude = lat.takeIf { haveLocation },
                longitude = lng.takeIf { haveLocation }
            )
            if (weather == null && haveLocation) {
                weather = weatherRepository.getWeather(lat, lng, weatherSettings.temperatureUnit)
                    .getOrNull()
                    ?.response
            }
            if (weather != null) {
                val triggerDate = java.time.Instant.ofEpochMilli(triggerTime)
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                val dayIndex = weather.daily?.time?.indexOfFirst { it == triggerDate.toString() } ?: -1
                if (dayIndex >= 0) {
                    val code = weather.daily?.weatherCode?.getOrNull(dayIndex)
                    if (code != null && isSnowOrIceCode(code)) {
                        // Saving an alarm inside its weather-lead window must
                        // not produce a past trigger — setAlarmClock() fires a
                        // past time immediately. Keep at least a minute out.
                        triggerTime = maxOf(
                            triggerTime - sanitizedAlarm.weatherEarlyMinutes * 60_000L,
                            System.currentTimeMillis() + 60_000L
                        )
                        if (allowWeatherLeadReason && effectiveScheduleReason == null) {
                            effectiveScheduleReason = AlarmIncidentEvent.REASON_AUTO_REARM_LEAD
                        }
                    }
                }
            }
        }

        ArmedOccurrences.set(
            context,
            sanitizedAlarm.id,
            ArmedOccurrences.Record(triggerTime, occurrence, ArmedOccurrences.zoneIdFor(sanitizedAlarm))
        )
        armOccurrence(sanitizedAlarm, triggerTime, effectiveScheduleReason)
        requestWidgetUpdateIfNeeded(requestWidgetUpdate)
        syncBedtimeDndRule()
    }

    /**
     * Cancel a scheduled alarm and any associated workers/services.
     *
     * [keepFollowUps] leaves the guardian and the wake-up check running. They
     * follow the last ring, not the next one, so a caller that only moves an
     * alarm to another time mustn't take them down with the old arm.
     */
    fun cancel(alarmId: Long, keepFollowUps: Boolean = false) {
        val wasArmed = isArmed(alarmId)
        cancelScheduledEntries(alarmId, includeFollowUpWorkers = !keepFollowUps)
        // A snoozed ring went with the arm, so its countdown goes too.
        SnoozeCountdownReceiver.cancelFor(
            context,
            alarmId,
            snoozedHere = AlarmRuntimeState.snoozeCount(context, alarmId) > 0
        )
        // The occurrence is over, so its snooze tally must not carry into the
        // next one. A leftover count at or past the cap would otherwise make a
        // fresh ring open with snooze already withdrawn.
        AlarmRuntimeState.clear(context, alarmId)
        CalendarSkipMarks.clear(context, alarmId)
        HolidaySkipMarks.clear(context, alarmId)
        SkippedOccurrences.clear(context, alarmId)
        HeldByPause.release(context, alarmId)
        WidgetUpdater.requestUpdate(context)
        // Without this row the incident log only ever says "armed", so an app
        // closure report would count a deleted alarm as still due. Only a live
        // arm gets one, or every pass that cancels an alarm already off would
        // push real rings out of the 100-row log.
        if (wasArmed) recordCancelled(alarmId)
    }

    /**
     * A schedule() works the next time out from the alarm's settings, which
     * replaces a snoozed ring on the same PendingIntent. The countdown and
     * the snooze tally of that ring end with it. While the alarm rings, the
     * tally belongs to the ring, so a reschedule then leaves it alone.
     */
    private fun endSnoozeUnlessRinging(alarmId: Long) {
        if (isRinging(alarmId)) return
        val snoozed = AlarmRuntimeState.snoozeCount(context, alarmId) > 0
        SnoozeCountdownReceiver.cancelFor(context, alarmId, snoozedHere = snoozed)
        AlarmRuntimeState.clear(context, alarmId)
    }

    /**
     * When the pause holding [alarm] back ends, or 0 when nothing holds it:
     * "Pause alarms" for every alarm, or the alarm's own "pause until a date".
     * The alarm's own pause is the instant it may ring again, so the floor
     * sits a millisecond before it and a ring at exactly that instant counts.
     */
    private fun pauseEnd(settings: AppSettings, alarm: Alarm, now: Long = System.currentTimeMillis()): Long {
        val everyAlarm = if (settings.isPaused(now)) settings.pauseUntilMillis else 0L
        val ownPause = if (alarm.isPausedAt(now)) alarm.pausedUntilMillis - 1L else 0L
        return maxOf(everyAlarm, ownPause)
    }

    /**
     * The changed next ring [alarm] still has to come, or null. One that is
     * behind us is taken off the row. Its normal ring that day is done with it
     * only when it did ring: after a pause, or with the phone off, it didn't,
     * and the normal one is what still wakes the user.
     */
    private suspend fun settledOneOff(alarm: Alarm, notBeforeMillis: Long): OneOffRing? {
        val oneOff = OneOffRing.of(alarm) ?: return null
        val at = oneOff.millis(alarm)
        val now = System.currentTimeMillis()
        // Past this, a caller that ended or skipped it has settled its normal ring too.
        val doneThrough = maxOf(notBeforeMillis, skippedThrough(alarm))
        if (at > maxOf(doneThrough, now)) return oneOff
        if (at > doneThrough && hasRung(alarm.id, at)) {
            normalRingOn(alarm, oneOff.replaces)?.takeIf { it > now }?.let { rememberDone(alarm, it) }
        }
        repository.updateOneOffRing(alarm.id, "", "")
        return null
    }

    private suspend fun hasRung(alarmId: Long, at: Long): Boolean =
        DirectBootAlarmCache.rangBeforeUnlock(context, alarmId, at) ||
            alarmIncidentRepository.firedCount(alarmId, at) > 0

    /**
     * True while a pause, time away, or a holiday or tagged day it stands in
     * for keeps a changed ring from ringing. It stays on the row, so it counts
     * again when that ends in time.
     */
    private suspend fun isRuledOut(
        oneOff: OneOffRing,
        alarm: Alarm,
        floor: Long,
        settings: AppSettings
    ): Boolean {
        val at = oneOff.millis(alarm)
        if (at <= floor || VacationAlarmPolicy.isInsideVacationWindow(settings, at)) return true
        if (alarm.skipOnHolidays && settings.holidayAutoSkipEnabled &&
            holidayRepository.isHoliday(oneOff.replaces)
        ) {
            return true
        }
        if (!CalendarSkipPolicy.isActive(alarm.skipCalendarTag) || !calendarRepository.hasReadPermission()) return false
        CalendarSkipWatchWorker.watch(context)
        return isCalendarSkipDay(
            oneOff.replaces, alarm.skipCalendarTag, alarm.schedulingZone(ZoneId.systemDefault())
        )
    }

    /** True when nothing rings ahead of the changed ring: [normal] comes later, isn't there, or is the one it replaces. */
    private fun OneOffRing.goesBefore(normal: Long, alarm: Alarm): Boolean =
        normal <= System.currentTimeMillis() || normal >= millis(alarm) || dayOf(normal, alarm) == replaces

    /**
     * Set as given, without the snow lead: the user picked this time. The
     * record keeps the ring it stands in for, so ending it ends both.
     */
    private suspend fun armOneOff(
        alarm: Alarm,
        oneOff: OneOffRing,
        scheduleReasonCode: String?,
        requestWidgetUpdate: Boolean
    ) {
        val at = oneOff.millis(alarm)
        ArmedOccurrences.set(
            context,
            alarm.id,
            ArmedOccurrences.Record(
                trigger = at,
                occurrence = normalRingOn(alarm, oneOff.replaces) ?: at,
                zoneId = ArmedOccurrences.zoneIdFor(alarm)
            )
        )
        armOccurrence(alarm, at, scheduleReasonCode)
        requestWidgetUpdateIfNeeded(requestWidgetUpdate)
        syncBedtimeDndRule()
    }

    private fun dayOf(millis: Long, alarm: Alarm): LocalDate =
        Instant.ofEpochMilli(millis).atZone(alarm.schedulingZone(ZoneId.systemDefault())).toLocalDate()

    /** [alarm]'s own ring on [day], whatever has been changed or skipped, or null when it has none. */
    private fun normalRingOn(alarm: Alarm, day: LocalDate): Long? {
        val dayBefore = day.atStartOfDay(alarm.schedulingZone(ZoneId.systemDefault())).minusNanos(1_000_000L)
        return calculator.calculate(alarm, dayBefore).takeIf { it > 0L && dayOf(it, alarm) == day }
    }

    /** The normal ring the next one stands for, or null while [alarm] rings, is snoozed or has none. */
    private fun nextNormalRing(alarm: Alarm): ZonedDateTime? {
        val now = System.currentTimeMillis()
        if (!alarm.isEnabled || !alarm.isRecurringSchedule || alarm.nextTriggerTime <= now) return null
        if (isRinging(alarm.id) || isSnoozed(alarm.id, now)) return null
        val day = OneOffRing.of(alarm)?.takeIf { it.isNextRingOf(alarm) }?.replaces
            ?: dayOf(occurrenceOf(alarm.id, alarm.nextTriggerTime), alarm)
        return normalRingOn(alarm, day)?.let {
            Instant.ofEpochMilli(it).atZone(alarm.schedulingZone(ZoneId.systemDefault()))
        }
    }

    /**
     * "Change only the next ring": [alarm] rings at [time] in place of the ring
     * it is set for, and at its normal times again after that.
     */
    suspend fun changeNextRing(alarm: Alarm, time: LocalTime): NextRingChange {
        val normal = nextNormalRing(alarm) ?: return NextRingChange.REFUSED
        val now = LocalDateTime.now(normal.zone)
        return moveRing(alarm, normal, OneOffRing.near(normal.toLocalDateTime(), time, now))
    }

    /** [changeNextRing] to the moment [trigger]. False when nothing changed. */
    suspend fun moveNextRing(alarm: Alarm, trigger: Long): Boolean {
        val normal = nextNormalRing(alarm) ?: return false
        val at = Instant.ofEpochMilli(trigger).atZone(normal.zone).toLocalDateTime()
        return moveRing(alarm, normal, at) in setOf(NextRingChange.CHANGED, NextRingChange.NORMAL)
    }

    private suspend fun moveRing(alarm: Alarm, normal: ZonedDateTime, at: LocalDateTime): NextRingChange {
        val replaces = normal.toLocalDate()
        val atMillis = OneOffRing(at, replaces).millis(alarm)
        val ringAfter = calculator.calculate(alarm, normal)
        if (atMillis <= System.currentTimeMillis()) return NextRingChange.PASSED
        if (atMillis == normal.toInstant().toEpochMilli()) {
            restoreNextRing(alarm.withoutOneOffRing())
            return NextRingChange.NORMAL
        }
        // The alarm would ring normally before its changed ring.
        if (ringAfter in 1L..atMillis) return NextRingChange.REFUSED
        restoreNextRing(alarm.withOneOffRing(at, replaces))
        if (repository.getById(alarm.id)?.nextTriggerTime == atMillis) return NextRingChange.CHANGED
        // A pause covers that time, or exact alarms are off.
        restoreNextRing(alarm)
        return NextRingChange.REFUSED
    }

    /** Sets [alarm] to the changed next ring it carries, or to its normal one when it carries none. */
    suspend fun restoreNextRing(alarm: Alarm) {
        repository.updateOneOffRing(alarm.id, alarm.oneOffRingAt, alarm.oneOffReplacesDate)
        schedule(alarm)
    }

    /** When a new [alarm] with no skips of its own would first ring. */
    suspend fun nextRingOf(alarm: Alarm): Long {
        val pausedUntil = pauseEnd(preferencesManager.getCurrentSettings(), alarm)
        return if (pausedUntil > System.currentTimeMillis()) {
            calculator.calculate(alarm, Instant.ofEpochMilli(pausedUntil).atZone(ZoneId.systemDefault()))
        } else {
            calculator.calculate(alarm)
        }
    }

    /**
     * Keeps a one-time [alarm] switched on when only the pause stands between
     * now and its date, with nothing armed. Returns false when its date is
     * behind us or something else rules it out.
     */
    private suspend fun holdForPause(alarm: Alarm, withoutPause: Long, floor: Long): Boolean {
        val now = System.currentTimeMillis()
        if (floor <= now || floor <= withoutPause) return false
        val dueAt = calculator.calculate(
            alarm,
            Instant.ofEpochMilli(maxOf(withoutPause, now)).atZone(ZoneId.systemDefault())
        )
        if (dueAt <= now) return false
        repository.updateNextTrigger(alarm.id, 0)
        HeldByPause.hold(context, alarm.id, dueAt)
        return true
    }

    /** The date of an alarm held by a pause has come. Switches it off and says so. */
    suspend fun settleHeldAlarm(alarmId: Long) {
        // Ended or moved in the meantime: whatever did that has set it again.
        if (HeldByPause.dueAt(context, alarmId) !in 1L..System.currentTimeMillis()) return
        val alarm = repository.getById(alarmId)
        if (alarm?.isEnabled == true) schedule(alarm) else HeldByPause.release(context, alarmId)
    }

    /**
     * Marks the ring a repeating [alarm] is set for as skipped, so no later
     * pass arms it again, and returns the earliest time the next one may ring.
     * Call it after [cancel], which forgets an older skip, and hand the result
     * to [schedule] as its floor.
     */
    fun markSkipped(alarm: Alarm): Long {
        val now = System.currentTimeMillis()
        val skipped = occurrenceOf(alarm.id, alarm.nextTriggerTime)
        if (skipped > now) rememberDone(alarm, skipped)
        return maxOf(skipped, now) + 60_000L
    }

    /**
     * The alarm's own time that a ring at [trigger] belongs to, or [trigger]
     * itself when that is later (a snooze). A ring moved ahead for snow or from
     * the widget comes before its own time, and looking for the next ring from
     * the early one would find the same occurrence again.
     */
    private fun occurrenceOf(alarmId: Long, trigger: Long): Long =
        maxOf(trigger, ArmedOccurrences.find(context, alarmId, trigger)?.occurrence ?: 0L)

    private fun rememberDone(alarm: Alarm, occurrence: Long) {
        if (!alarm.isRecurringSchedule) return
        SkippedOccurrences.set(
            context,
            alarm.id,
            Instant.ofEpochMilli(occurrence).atZone(alarm.schedulingZone(ZoneId.systemDefault())).toLocalDateTime()
        )
    }

    /** Where the search for the next ring starts because of a skipped one, or 0. */
    private fun skippedThrough(alarm: Alarm): Long {
        if (!alarm.isRecurringSchedule) return 0L
        val skipped = SkippedOccurrences.find(context, alarm.id) ?: return 0L
        // Sunrise moves with each location update, and one that moved later
        // would come after the skipped time on the same day.
        val margin = if (alarm.solarOffsetMinutes != 0) SOLAR_SKIP_MARGIN_MS else 60_000L
        val through = skipped.atZone(alarm.schedulingZone(ZoneId.systemDefault())).toInstant().toEpochMilli() + margin
        if (through > System.currentTimeMillis()) return through
        SkippedOccurrences.clear(context, alarm.id)
        return 0L
    }

    private fun isRinging(alarmId: Long): Boolean {
        val ringing = AlarmService.activeAlarm.get() ?: return false
        return ringing.alarmId == alarmId && !ringing.isTestRun
    }

    /**
     * A one-shot the scheduler switched off is done with its occurrence, so a
     * snooze count left by a ring that never ended (the process died
     * mid-snooze) must not carry into the ring after it's switched back on. A
     * ring of it that is still going keeps its count.
     */
    private fun clearSwitchedOffOneShot(alarmId: Long) {
        if (!isRinging(alarmId)) AlarmRuntimeState.clear(context, alarmId)
    }

    /**
     * Takes an alarm off AlarmManager without turning it off (a pause, a
     * skipped or suppressed occurrence, exact alarms revoked) and logs the
     * disarm the way [cancel] does. Only an alarm whose PendingIntent was
     * still registered gets the row, so the passes that keep finding it
     * disarmed don't fill the 100-row incident log.
     */
    private fun disarm(alarmId: Long) {
        val wasArmed = isArmed(alarmId)
        cancelScheduledEntries(alarmId)
        if (wasArmed) recordCancelled(alarmId)
    }

    /**
     * True while the alarm's fire PendingIntent is registered. A cancel or a
     * failed first arm drops it, and so does a failed schedule() or
     * scheduleAt() (an exact snooze arm included) once the occurrence it held
     * is on record as gone off. A ring doesn't, and neither does a failed
     * re-arm that keeps one that may still fire or a failed inexact snooze
     * arm, so true doesn't mean AlarmManager still holds it.
     */
    fun isArmed(alarmId: Long): Boolean = PendingIntent.getBroadcast(
        context,
        alarmId.toInt(),
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_ALARM_FIRE),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
    ) != null

    private fun recordCancelled(alarmId: Long) = recordScheduleIncident(
        alarmId = alarmId,
        fireId = "",
        triggerTime = 0L,
        status = AlarmIncidentEvent.STATUS_SUCCEEDED,
        reasonCode = AlarmIncidentEvent.REASON_CANCELLED
    )

    /**
     * Schedule a snoozed alarm to fire after the snooze duration.
     * @param customMinutes Override snooze duration (null = use alarm's default)
     */
    suspend fun scheduleSnooze(alarm: Alarm, customMinutes: Int? = null): Boolean {
        val minutes = customMinutes ?: alarm.snoozeDurationMinutes
        val snoozeTime = System.currentTimeMillis() + (minutes * 60 * 1000L)
        if (!canScheduleExactAlarms()) {
            // Exact-alarm access was revoked mid-ring. The service has already
            // recorded and announced the snooze, so silently dropping it is
            // the worst outcome — arm an inexact wakeup (fires within the Doze
            // maintenance window) and leave an incident record.
            val sanitizedAlarm = alarm.sanitized()
            val fireId = AlarmIncidentEvent.fireIdFor(sanitizedAlarm.id, snoozeTime)
            repository.updateNextTrigger(sanitizedAlarm.id, snoozeTime)
            return try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    snoozeTime,
                    createPendingIntent(sanitizedAlarm.id, snoozeTime, fireId)
                )
                recordScheduleIncident(
                    alarmId = sanitizedAlarm.id,
                    fireId = fireId,
                    triggerTime = snoozeTime,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "SNOOZE_INEXACT_NO_EXACT_PERMISSION"
                )
                AlarmRuntimeState.setSnoozedUntil(context, sanitizedAlarm.id, snoozeTime)
                true
            } catch (e: Exception) {
                recordScheduleIncident(
                    alarmId = sanitizedAlarm.id,
                    fireId = fireId,
                    triggerTime = snoozeTime,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = "SNOOZE_INEXACT_FAILED_${e.javaClass.simpleName}"
                )
                false
            }
        }
        return scheduleAt(alarm, snoozeTime, snoozeArm = true)
    }

    /**
     * Schedule a one-off snooze at a user-selected wall-clock time. The target
     * is stored in the alarm row before returning, so a service restart or
     * reboot reschedules the same occurrence instead of reverting to the
     * alarm's normal repeat calculation.
     */
    suspend fun scheduleSnoozeAt(alarm: Alarm, snoozeAtMillis: Long): Boolean {
        val snoozeTime = snoozeAtMillis.coerceAtLeast(System.currentTimeMillis() + 1_000L)
        if (!canScheduleExactAlarms()) {
            val sanitizedAlarm = alarm.sanitized()
            val fireId = AlarmIncidentEvent.fireIdFor(sanitizedAlarm.id, snoozeTime)
            repository.updateNextTrigger(sanitizedAlarm.id, snoozeTime)
            return try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    snoozeTime,
                    createPendingIntent(sanitizedAlarm.id, snoozeTime, fireId)
                )
                recordScheduleIncident(
                    alarmId = sanitizedAlarm.id,
                    fireId = fireId,
                    triggerTime = snoozeTime,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "SNOOZE_AT_INEXACT_NO_EXACT_PERMISSION"
                )
                AlarmRuntimeState.setSnoozedUntil(context, sanitizedAlarm.id, snoozeTime)
                true
            } catch (e: Exception) {
                recordScheduleIncident(
                    alarmId = sanitizedAlarm.id,
                    fireId = fireId,
                    triggerTime = snoozeTime,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = "SNOOZE_AT_INEXACT_FAILED_${e.javaClass.simpleName}"
                )
                false
            }
        }
        return scheduleAt(alarm, snoozeTime, snoozeArm = true)
    }

    /**
     * Register a precomputed trigger time without recalculating it.
     * Useful for snooze, skip-next, quick alarms, and restored exact alarms.
     *
     * [snoozeArm] marks the snooze itself. Any other call replaces a live
     * snoozed ring on the same PendingIntent (the widget's +/-10, a pause, a
     * restore), so a plain alarm's snooze and countdown end with it, and an
     * alarm that needs its challenge to stop keeps its snoozed ring where it
     * is, through a pause too, until the challenge is solved.
     */
    suspend fun scheduleAt(
        alarm: Alarm,
        triggerTime: Long,
        requestWidgetUpdate: Boolean = true,
        snoozeArm: Boolean = false
    ): Boolean {
        val sanitizedAlarm = alarm.sanitized()
        val now = System.currentTimeMillis()
        val snoozedUntil = AlarmRuntimeState.snoozedUntil(context, sanitizedAlarm.id)
        val liveSnooze = !snoozeArm && snoozedUntil > now && !isRinging(sanitizedAlarm.id)
        val keepsSnoozedRing = liveSnooze && SnoozedAlarmLock.isLocked(context, sanitizedAlarm, now)
        val armAt = if (keepsSnoozedRing) snoozedUntil else triggerTime
        if (!canScheduleExactAlarms()) {
            if (keepsSnoozedRing) {
                return scheduleSnoozeAt(sanitizedAlarm, snoozedUntil)
            }
            disarm(sanitizedAlarm.id)
            repository.updateNextTrigger(sanitizedAlarm.id, 0)
            requestWidgetUpdateIfNeeded(requestWidgetUpdate)
            return false
        }
        // v1.11.6 (roadmap N6): respect "Pause alarms" for snooze + quick-add
        // paths too, so snoozing inside a pause window doesn't sneak past it.
        // An alarm that needs its challenge to stop is the exception: dropping
        // its snoozed ring would end it without the challenge. A time inside
        // the pause gives way to the alarm's first ring after it, which
        // schedule() works out (ending a live snooze on the way).
        val passesPause = keepsSnoozedRing || (snoozeArm && SnoozeCapPolicy.hasDismissGate(sanitizedAlarm))
        if (!passesPause && armAt <= pauseEnd(preferencesManager.getCurrentSettings(), sanitizedAlarm, now)) {
            schedule(sanitizedAlarm, requestWidgetUpdate)
            return false
        }
        if (liveSnooze && !keepsSnoozedRing && triggerTime != snoozedUntil) {
            endSnoozeUnlessRinging(sanitizedAlarm.id)
        }

        ArmedOccurrences.set(
            context,
            sanitizedAlarm.id,
            if (snoozeArm && takesLaterRingsPlace(sanitizedAlarm, armAt)) {
                ArmedOccurrences.Record(trigger = armAt, occurrence = armAt, zoneId = "")
            } else {
                ArmedOccurrences.forGivenTrigger(context, sanitizedAlarm, armAt)
            }
        )
        armOccurrence(
            sanitizedAlarm,
            armAt,
            snoozedRing = snoozeArm || (snoozedUntil > now && armAt == snoozedUntil)
        )
        requestWidgetUpdateIfNeeded(requestWidgetUpdate)
        // Recorded before the bedtime sync, which tells a snoozed ring from a
        // new morning by it. Written after, a 12 or 24 hour snooze moved
        // bedtime to eight hours before the snoozed ring.
        if (snoozeArm) AlarmRuntimeState.setSnoozedUntil(context, sanitizedAlarm.id, armAt)
        syncBedtimeDndRule()
        return true
    }

    /**
     * True when a snooze to [armAt] takes over a row already set for a later
     * ring: the wake-up check rang again, a pass ran while it rang, or a skip
     * was undone. Counted as that later ring, the end of the snooze would mark
     * it done and it would never ring. A smart-wake ring ahead of its time is
     * snoozed on a row that still holds that same ring.
     */
    private fun takesLaterRingsPlace(alarm: Alarm, armAt: Long): Boolean {
        val firstRingAt = AlarmRuntimeState.rememberedFirstRing(context, alarm.id)
        return alarm.isRecurringSchedule && firstRingAt > 0L && alarm.nextTriggerTime != armAt &&
            alarm.nextTriggerTime > maxOf(firstRingAt, System.currentTimeMillis())
    }

    /**
     * Reschedule all enabled alarms. Called after boot and app update.
     * Preserves existing future nextTriggerTime (e.g., from skip-next or snooze)
     * to avoid undoing user actions, unless the phone has changed time zone since
     * it was worked out: 7:00 AM means 7:00 AM where the phone is now.
     */
    suspend fun rescheduleAll(forceRecalculate: Boolean = false) {
        rescheduleAllInBatches(forceRecalculate = forceRecalculate)
    }

    /**
     * Reschedule enabled alarms in batches so WorkManager recovery paths can
     * handle large alarm libraries without receiver ANRs or redundant widget
     * refreshes after every single AlarmManager registration.
     *
     * @return number of enabled alarms processed.
     */
    suspend fun rescheduleAllInBatches(
        forceRecalculate: Boolean = false,
        batchSize: Int = 25,
        leaveAlone: Long? = null
    ): Int {
        val now = System.currentTimeMillis()
        val enabledAlarms = repository.getEnabled()
        val safeBatchSize = batchSize.coerceAtLeast(1)
        DirectBootAlarmCache.clear(context)
        enabledAlarms.chunked(safeBatchSize).forEach { batch ->
            batch.forEach { alarm ->
                // About to ring again after a restart. The end of that ring
                // sets the next one, or switches the alarm off.
                if (alarm.id == leaveAlone) return@forEach
                if (DirectBootAlarmCache.consumeFiredOneShotMarker(context, alarm, now)) {
                    repository.setEnabled(alarm.id, enabled = false, nextTrigger = 0)
                    disarm(alarm.id)
                    clearSwitchedOffOneShot(alarm.id)
                    return@forEach
                }
                if (alarm.nextTriggerTime > now && !needsNewClockTime(alarm, now) &&
                    // A stored trigger earlier than the natural next occurrence
                    // is a live snooze (or weather/smart early fire). Forced
                    // recalculation passes — including the automatic dashboard
                    // location/solar refresh — must not silently un-snooze it.
                    // Anything else a pass without force finds is still valid
                    // and only has to be registered again.
                    // A changed next ring can be snoozed past the time it
                    // stood in for, and before it rings schedule() decides.
                    (!forceRecalculate || isSetForAnInstant(alarm) || isSnoozed(alarm.id, now) ||
                        (!hasOneOffAhead(alarm, now) &&
                            alarm.nextTriggerTime < calculator.calculate(alarm.sanitized())))
                ) {
                    scheduleExistingTrigger(
                        alarm = alarm,
                        triggerTime = alarm.nextTriggerTime,
                        requestWidgetUpdate = false
                    )
                } else {
                    // Needs recalculation (past or unset trigger time)
                    schedule(
                        alarm,
                        requestWidgetUpdate = false,
                        allowWeatherLeadReason = true
                    )
                }
            }
            yield()
        }
        WidgetUpdater.requestUpdate(context)
        syncBedtimeDndRule()
        rearmBedtimeReminder()
        return enabledAlarms.size
    }

    /**
     * True when [alarm]'s stored ring is the clock time of a zone the phone has
     * left. A snooze counts minutes from the ring, so no zone change moves it.
     */
    private fun needsNewClockTime(alarm: Alarm, now: Long): Boolean =
        ArmedOccurrences.isFromAnotherZone(context, alarm.sanitized(), alarm.nextTriggerTime) &&
            !isSnoozed(alarm.id, now)

    private fun isSnoozed(alarmId: Long, now: Long): Boolean =
        AlarmRuntimeState.snoozedUntil(context, alarmId) > now

    private fun hasOneOffAhead(alarm: Alarm, now: Long): Boolean =
        OneOffRing.of(alarm)?.let { it.millis(alarm) > now } == true

    /**
     * A quick alarm or the calendar row: due at a moment, not at a clock time.
     * Its row holds a clock time too, but only as a copy, and working the ring
     * out from that copy in another zone would move it by hours.
     */
    private fun isSetForAnInstant(alarm: Alarm): Boolean = !alarm.isRecurringSchedule &&
        ArmedOccurrences.find(context, alarm.id, alarm.nextTriggerTime)?.zoneId?.isEmpty() == true

    /**
     * Boot, app updates, time and zone changes and exact alarm access all
     * end up in [rescheduleAllInBatches], and the bedtime reminder lives in
     * AlarmManager the same way the alarms do.
     */
    private suspend fun rearmBedtimeReminder() {
        try {
            BedtimeReminderScheduler.rearm(context, preferencesManager.getCurrentSettings())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("AlarmScheduler", "Bedtime reminder re-arm failed", e)
        }
    }

    /**
     * After a reboot or app update the snooze itself is re-armed from its
     * stored trigger, but its countdown notification and update alarm are
     * gone. Brings the countdown back while an enabled alarm is still armed
     * for the moment it counts down to, and clears it otherwise.
     */
    suspend fun restoreSnoozeCountdown() {
        val endAt = SnoozeCountdownReceiver.pendingEndAt(context)
        if (endAt <= 0L) return
        val stillArmed = repository.getEnabled().any { alarm ->
            abs(alarm.nextTriggerTime - endAt) <= SNOOZE_COUNTDOWN_MATCH_MILLIS && isArmed(alarm.id)
        }
        SnoozeCountdownReceiver.restore(context, stillArmed)
    }

    /**
     * Internal helper to schedule with AlarmManager at a specific time without recalculating.
     */
    private suspend fun scheduleExistingTrigger(
        alarm: Alarm,
        triggerTime: Long,
        requestWidgetUpdate: Boolean = true
    ) {
        val sanitizedAlarm = alarm.sanitized()
        if (!canScheduleExactAlarms()) {
            disarm(sanitizedAlarm.id)
            repository.updateNextTrigger(sanitizedAlarm.id, 0)
            requestWidgetUpdateIfNeeded(requestWidgetUpdate)
            return
        }

        val settings = preferencesManager.getCurrentSettings()
        val vacationAdjustment = VacationAlarmPolicy.adjustTrigger(
            alarm = sanitizedAlarm,
            initialTriggerTime = triggerTime,
            settings = settings,
            calculateFrom = calculator::calculate
        )

        scheduleAt(
            alarm = sanitizedAlarm,
            triggerTime = vacationAdjustment.triggerTime,
            requestWidgetUpdate = requestWidgetUpdate
        )
    }

    /**
     * After an alarm fires: if repeating, schedule next occurrence.
     * If one-shot, disable it.
     *
     * @param firedScheduledAt The occurrence that just completed (0 when
     * unknown). For repeating alarms the next occurrence is computed no
     * earlier than one minute past it: a smart-wake early fire dismissed
     * before the original minute would otherwise recompute "next" as the
     * same still-future occurrence and ring again minutes later.
     * @param wakeCheckRefire The ring that ended was the wake-up check ringing
     * an earlier occurrence again. A ring of the occurrence that ended last
     * counts the same way without it.
     * @param rang False when the phone was off at that time. A ring set ahead
     * of the alarm's own time then leaves the alarm's own time to wake the user.
     */
    suspend fun handleAlarmFired(
        alarmId: Long,
        firedScheduledAt: Long = 0L,
        wakeCheckRefire: Boolean = false,
        rang: Boolean = true
    ) {
        val alarm = repository.getById(alarmId) ?: return

        if (!alarm.isRecurringSchedule) {
            if (movedPastEndedRing(alarm, firedScheduledAt, wakeCheckRefire)) {
                AlarmRuntimeState.setLastEndedOccurrence(context, alarmId, firedScheduledAt)
                return
            }
            // A snooze of such a ring took the row's arm (holdNextArmForSnooze),
            // so the snooze's end puts the next meeting back.
            val resumeAt = AlarmRuntimeState.takeResumeAt(context, alarmId)
            if (resumeAt > maxOf(firedScheduledAt, System.currentTimeMillis()) && alarm.isEnabled &&
                alarm.profileName == CalendarAutoAlarmWorker.AUTO_PROFILE
            ) {
                scheduleAt(alarm, resumeAt)
                AlarmRuntimeState.setLastEndedOccurrence(context, alarmId, firedScheduledAt)
                return
            }
            // One-shot alarm: disable after firing. Also tear down any still-armed
            // exact-alarm entry. A normally-fired one-shot's PendingIntent was
            // already consumed by AlarmManager (this is a no-op), but a smart-wake
            // *early* fire bypasses that PendingIntent, so without this the original
            // exact alarm would fire a second time at the unmodified trigger minute.
            cancelMainScheduledAlarm(alarmId)
            // Ended before its time (a smart-wake early fire, or a snooze
            // dismissed early), it can still have a light-sleep window or a
            // sunrise going. The next schedule() clears a repeating alarm's.
            cancelSmartAlarmStart(alarmId)
            cancelSunrise(alarmId)
            repository.setEnabled(alarmId, enabled = false, nextTrigger = 0)
            // The Direct Boot cache can still hold this alarm at a time that
            // hasn't come yet: a snooze dismissed before it rang, or the
            // original minute of a smart-wake early fire. Left there, a reboot
            // before that time arms the pre-unlock fallback for an alarm that
            // is already off, and it rings anyway.
            if (DirectBootAlarmCache.removeIfMatches(context, alarmId)) {
                refillDirectBootCache(excludingId = alarmId)
            }
            AlarmRuntimeState.setLastEndedOccurrence(context, alarmId, firedScheduledAt)
            syncBedtimeDndRule()
        } else {
            // Repeating alarm: schedule next occurrence (FLAG_UPDATE_CURRENT
            // replaces any stale early-fire PendingIntent with the same requestCode).
            // One that rang ahead of its time is remembered, or the next pass
            // before that time would ring it again.
            val occurrence = if (rang) occurrenceOf(alarmId, firedScheduledAt) else firedScheduledAt
            if (occurrence > System.currentTimeMillis()) rememberDone(alarm, occurrence)
            schedule(
                alarm,
                notBeforeMillis = if (firedScheduledAt > 0L) occurrence + 60_000L else 0L
            )
            AlarmRuntimeState.setLastEndedOccurrence(context, alarmId, firedScheduledAt)
        }
    }

    /**
     * The calendar auto-alarm keeps a ring's wake-up check when it moves its
     * row on to the next meeting, and may re-arm a row whose ring was missed.
     * When the old occurrence rings again, the row already holds a newer arm
     * past it, which isn't the one that rang. Only that case qualifies. A
     * reschedule pass (time or zone change, app update) also moves a one-shot
     * past its ring while it rings, calendar row included, and that ring
     * still ends the row.
     *
     * A ring of an occurrence that already ended once comes from the wake-up
     * check or a missed-alarm replay. The service ending it may be a fresh
     * one that never got the wake-up check's flag, so the occurrence that
     * ended last is kept on disk. A replay marks its own time before it
     * starts. The mark is saved once the row is updated, so if the process
     * dies before that, handling the same ring again still treats it as the
     * first.
     */
    private fun movedPastEndedRing(alarm: Alarm, firedScheduledAt: Long, wakeCheckRefire: Boolean): Boolean {
        val reRing = wakeCheckRefire || (firedScheduledAt > 0L &&
            AlarmRuntimeState.lastEndedOccurrence(context, alarm.id) == firedScheduledAt)
        return reRing && firedScheduledAt > 0L && !alarm.isRecurringSchedule && alarm.isEnabled &&
            alarm.profileName == CalendarAutoAlarmWorker.AUTO_PROFILE &&
            alarm.nextTriggerTime > firedScheduledAt
    }

    /**
     * Called before a ring is snoozed. A snooze arms the row at the snooze
     * time under the row's own PendingIntent, so snoozing an ended ring of a
     * calendar row that already moved on to the next meeting would replace
     * that meeting's arm, and ending the snooze would then switch the row off.
     * The next meeting's time is kept so [handleAlarmFired] puts it back.
     */
    fun holdNextArmForSnooze(alarm: Alarm, ringScheduledAt: Long, wakeCheckRefire: Boolean) {
        if (movedPastEndedRing(alarm, ringScheduledAt, wakeCheckRefire)) {
            AlarmRuntimeState.setResumeAt(context, alarm.id, alarm.nextTriggerTime)
        }
    }

    /**
     * Cancels the main AlarmManager exact-alarm entry for [alarmId] without
     * touching the alarm row. Used by [SmartAlarmService] when it fires an alarm
     * early: the original exact alarm scheduled at the unmodified trigger time is
     * still armed and would otherwise fire a spurious second time. Safe no-op when
     * nothing is armed.
     */
    fun cancelMainScheduledAlarm(alarmId: Long) {
        val pendingIntent = createPendingIntent(alarmId)
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    /** True while [alarmId] is switched on and [triggerAt] is still its next ring. */
    suspend fun isStillDueAt(alarmId: Long, triggerAt: Long): Boolean =
        repository.getById(alarmId)?.let { it.isEnabled && it.nextTriggerTime == triggerAt } == true

    /**
     * Keeps the app-owned bedtime DND condition aligned with whichever enabled
     * alarm currently wakes the user next. No-ops unless the user enabled the
     * Bedtime DND preference and granted notification policy access. Also
     * moves bedtime to the next alarm when the user asked for that.
     */
    suspend fun syncBedtimeDndRule() {
        // Runs after every arm and disarm, so a bedtime that follows the next
        // alarm is moved here too. A failure there must never stop an alarm.
        val settings = try {
            BedtimeReminderScheduler.followNextAlarm(context, preferencesManager, repository)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("AlarmScheduler", "Bedtime from the next alarm failed", e)
            preferencesManager.getCurrentSettings()
        }
        if (!settings.bedtimeDndEnabled &&
            !BedtimeZenRuleManager.isPolicyAccessGranted(context)) {
            return
        }
        val nextAlarmTrigger = repository.getNextAlarm()?.nextTriggerTime
        BedtimeZenRuleManager.syncRule(context, settings, nextAlarmTrigger)
    }

    /**
     * Walks a repeating alarm's trigger past consecutive holidays (max 30
     * candidates, covering multi-week national holiday clusters). Returns null
     * when every candidate was a holiday — the caller suppresses that occurrence.
     */
    private suspend fun advanceTriggerPastHolidays(
        alarm: Alarm,
        startTrigger: Long,
        zone: ZoneId
    ): Long? {
        var trigger = startTrigger
        var attempts = 0
        while (attempts < 30) {
            val date = Instant.ofEpochMilli(trigger).atZone(zone).toLocalDate()
            if (!holidayRepository.isHoliday(date)) return trigger
            trigger = calculator.calculate(alarm, date.plusDays(1).atStartOfDay(zone))
            attempts++
        }
        val finalDate = Instant.ofEpochMilli(trigger).atZone(zone).toLocalDate()
        return if (holidayRepository.isHoliday(finalDate)) null else trigger
    }

    /** Notes which holiday took the ring at [skipped]. The name is only for show, so a failure drops it. */
    private suspend fun markHoliday(alarmId: Long, skipped: Long, zone: ZoneId) {
        val date = Instant.ofEpochMilli(skipped).atZone(zone).toLocalDate()
        val name = runCatching { holidayRepository.holidayName(date) }.getOrNull() ?: return
        HolidaySkipMarks.set(context, alarmId, HolidaySkipMarks.Mark(skipped, name))
    }

    private suspend fun advanceTriggerPastCalendarTag(
        alarm: Alarm,
        startTrigger: Long,
        tag: String,
        zone: ZoneId
    ): Long? {
        var trigger = startTrigger
        var attempts = 0
        while (attempts < 30) {
            val date = Instant.ofEpochMilli(trigger).atZone(zone).toLocalDate()
            if (!isCalendarSkipDay(date, tag, zone)) return trigger
            trigger = calculator.calculate(alarm, date.plusDays(1).atStartOfDay(zone))
            attempts++
        }
        val finalDate = Instant.ofEpochMilli(trigger).atZone(zone).toLocalDate()
        return if (isCalendarSkipDay(finalDate, tag, zone)) null else trigger
    }

    /** A provider failure reads as "not tagged": a skipped alarm is the worse mistake. */
    private suspend fun isCalendarSkipDay(date: LocalDate, tag: String, zone: ZoneId): Boolean {
        val (start, end) = CalendarSkipPolicy.queryWindow(date, zone)
        val events = withContext(Dispatchers.IO) {
            calendarRepository.getEventsOverlapping(start, end).getOrNull()
        } ?: return false
        return CalendarSkipPolicy.shouldSkip(date, tag, events, zone)
    }

    /**
     * Re-runs the calendar skip for every enabled alarm with a tag, after the
     * calendar changed.
     *
     *  - A live snooze (a stored trigger earlier than the natural next
     *    occurrence) is left alone, as the forced reschedule does.
     *  - A changed next ring is worked out again from the start, since the day
     *    it stands in for may have got the tag or lost it.
     *  - An alarm the calendar moved is recomputed from the trigger it was
     *    moved from, so removing the tag from the event brings it back.
     *  - Any other stored future trigger is only checked from where it is: a
     *    newly tagged day moves it later, but a skip-next or a dismissed early
     *    fire is never undone by a calendar sync.
     */
    suspend fun rescheduleCalendarTaggedAlarms(): Int {
        val now = System.currentTimeMillis()
        val tagged = repository.getEnabled()
            .filter { CalendarSkipPolicy.isActive(it.sanitized().skipCalendarTag) }
        tagged.forEach { alarm ->
            if (isSnoozed(alarm.id, now)) return@forEach
            if (hasOneOffAhead(alarm, now)) {
                schedule(alarm, requestWidgetUpdate = false)
                return@forEach
            }
            // A ring from another zone isn't one to keep or to count from.
            val stored = alarm.nextTriggerTime.takeUnless { needsNewClockTime(alarm, now) } ?: 0L
            if (stored > now && stored < calculator.calculate(alarm.sanitized())) return@forEach
            val origin = CalendarSkipMarks.origin(context, alarm.id)
            val floor = when {
                origin != null -> if (origin > now) origin - 1 else 0L
                stored > now -> stored - 1
                else -> 0L
            }
            schedule(alarm, requestWidgetUpdate = false, notBeforeMillis = floor)
        }
        if (tagged.isNotEmpty()) WidgetUpdater.requestUpdate(context)
        return tagged.size
    }

    private fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun requestWidgetUpdateIfNeeded(requestWidgetUpdate: Boolean) {
        if (requestWidgetUpdate) {
            WidgetUpdater.requestUpdate(context)
        }
    }

    /** The app's settings can't be read before the first unlock, so the time is written out now. */
    private suspend fun is24HourClock(): Boolean = preferencesManager.getCurrentSettings().is24HourFormat

    private suspend fun cacheForDirectBoot(alarm: Alarm, triggerTime: Long) {
        if (DirectBootAlarmCache.saveIfEarlier(context, alarm, triggerTime, is24Hour = is24HourClock())) {
            refillDirectBootCache(excludingId = alarm.id)
        }
    }

    /**
     * The Direct Boot cache holds one alarm, the next to ring. When that alarm
     * moves later (a repeating alarm rolling to next week after it rings, or an
     * edit) or goes away, a different enabled alarm may be next now. Without
     * this it has no pre-unlock fallback until the next full reschedule.
     */
    private suspend fun refillDirectBootCache(excludingId: Long) = directBootRefillLock.withLock {
        val now = System.currentTimeMillis()
        repository.getEnabled()
            .filter { it.id != excludingId && it.nextTriggerTime > now }
            .minByOrNull { it.nextTriggerTime }
            ?.let { DirectBootAlarmCache.offerIfEarlier(context, it.sanitized(), it.nextTriggerTime, now, is24HourClock()) }
    }

    /**
     * The time [alarmId]'s registered PendingIntent carries, or null when
     * there's nothing to keep. Every arm stores its trigger just before it is
     * set, and a failed re-arm stores the kept time back. isArmed() only sees
     * that the PendingIntent exists, and nothing cancels it when it fires, so
     * a stored time already behind us counts as spent once the log shows that
     * occurrence went off ([AlarmIncidentRepository.firedCount]). Until then
     * it may still be coming, since the inexact fallback can arrive late. A row saved over since (the editor writes 0)
     * gives 0, which marks a ring as an unknown occurrence.
     */
    private suspend fun liveArmTrigger(alarmId: Long): Long? {
        if (!isArmed(alarmId)) return null
        val stored = repository.getById(alarmId)?.nextTriggerTime ?: 0L
        val spent = stored in 1..System.currentTimeMillis() &&
            alarmIncidentRepository.firedCount(alarmId, stored) > 0
        return stored.takeUnless { spent }
    }

    /**
     * FLAG_UPDATE_CURRENT hands back the PendingIntent a live arm holds and
     * writes this attempt's time into it. Left there, the old arm would ring
     * as the new occurrence and the dismiss would skip that one, so a failed
     * re-arm puts [kept] back. With nothing to keep, the PendingIntent is
     * dropped, whether this attempt created it or a ring left it behind, or
     * isArmed() would read it as armed.
     */
    private fun undoFailedArm(pendingIntent: PendingIntent, alarmId: Long, kept: Long?) {
        if (kept == null) pendingIntent.cancel() else createPendingIntent(alarmId, kept)
    }

    /**
     * Reads the live arm, stores [triggerTime], arms it, and stores the kept
     * time back when the arm fails. Calls for one alarm take turns here, so
     * the live time a call read is still the live arm when it puts it back.
     *
     * The smart window, the sunrise, the weather refresh, the monthly
     * reminders and the Direct Boot copy follow the arm AlarmManager still
     * holds. A kept time that is unknown (0) or already behind us gives them
     * nothing to follow, so they take [triggerTime]. The fire watchdog always
     * takes [triggerTime]: while the arm keeps failing, it is what can still
     * ring that occurrence.
     */
    private suspend fun armOccurrence(
        alarm: Alarm,
        triggerTime: Long,
        scheduleReasonCode: String? = null,
        snoozedRing: Boolean = false
    ) {
        HeldByPause.release(context, alarm.id)
        armLocks.getOrPut(alarm.id) { Mutex() }.withLock {
            val liveTrigger = liveArmTrigger(alarm.id)
            repository.updateNextTrigger(alarm.id, triggerTime)
            val kept = scheduleAlarmClock(alarm.id, triggerTime, liveTrigger, scheduleReasonCode)
            if (kept != null) repository.updateNextTrigger(alarm.id, kept)
            val ringsAt = kept?.takeIf { it > System.currentTimeMillis() } ?: triggerTime
            cacheForDirectBoot(alarm, ringsAt)
            scheduleSupportingWork(alarm, ringsAt, watchdogAt = triggerTime, snoozedRing = snoozedRing)
        }
    }

    /**
     * Returns the time of the arm a failed re-arm kept, which the caller
     * stores back, or null when this arm was set or there was nothing to keep.
     * Only [armOccurrence] calls it, one call per alarm at a time.
     */
    private fun scheduleAlarmClock(
        alarmId: Long,
        triggerTime: Long,
        liveTrigger: Long?,
        scheduleReasonCode: String? = null
    ): Long? {
        DirectBootAlarmCache.cancelScheduledFallback(context, alarmId)
        val fireId = AlarmIncidentEvent.fireIdFor(alarmId, triggerTime)
        val showAlarmClockIcon = preferencesManager.getCachedSettings().showAlarmClockIcon
        recordScheduleIncident(
            alarmId = alarmId,
            fireId = fireId,
            triggerTime = triggerTime,
            status = AlarmIncidentEvent.STATUS_REQUESTED,
            reasonCode = if (showAlarmClockIcon) "SET_ALARM_CLOCK" else "SET_EXACT_ALLOW_WHILE_IDLE"
        )
        // Checked again just before createPendingIntent registers one: a cancel
        // since liveArmTrigger leaves no arm to keep.
        val kept = liveTrigger?.takeIf { isArmed(alarmId) }
        val pendingIntent = createPendingIntent(alarmId, triggerTime, fireId)
        // v1.6.3: `canScheduleExactAlarms()` is checked upstream, but the
        // permission can be revoked between the check and this call (rare but
        // possible — Settings → "Alarms & reminders" toggle is async). Some
        // OEMs also throw SecurityException from `setAlarmClock()` even when
        // the permission appears granted (notably Samsung One UI 6 in
        // background-restricted state). Fall back to inexact-allow-while-idle
        // so the alarm still fires within the 1-2 minute Doze window instead
        // of vanishing silently.
        try {
            if (showAlarmClockIcon) {
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerTime, createShowIntent(alarmId)),
                    pendingIntent
                )
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            }
            recordScheduleIncident(
                alarmId = alarmId,
                fireId = fireId,
                triggerTime = triggerTime,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = scheduleReasonCode ?: if (showAlarmClockIcon) "SET_ALARM_CLOCK" else "SET_EXACT_ALLOW_WHILE_IDLE"
            )
        } catch (e: SecurityException) {
            android.util.Log.w(
                "AlarmScheduler",
                "Preferred alarm registration denied for alarm $alarmId — falling back to inexact",
                e
            )
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
                recordScheduleIncident(
                    alarmId = alarmId,
                    fireId = fireId,
                    triggerTime = triggerTime,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "SET_AND_ALLOW_WHILE_IDLE_AFTER_SECURITY_EXCEPTION"
                )
            } catch (e2: Exception) {
                android.util.Log.e(
                    "AlarmScheduler",
                    "Inexact fallback also failed for alarm $alarmId",
                    e2
                )
                undoFailedArm(pendingIntent, alarmId, kept)
                recordScheduleIncident(
                    alarmId = alarmId,
                    fireId = fireId,
                    triggerTime = triggerTime,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = "SET_AND_ALLOW_WHILE_IDLE_FAILED_${e2.javaClass.simpleName}"
                )
                return kept
            }
        } catch (e: Exception) {
            // Defensive: AlarmManager has been seen to throw RuntimeException on
            // device-admin policy clamps. Log so users with crash-log access can
            // diagnose; the WidgetUpdater will still show "no scheduled alarm".
            android.util.Log.e(
                "AlarmScheduler",
                "Unexpected error scheduling alarm $alarmId",
                e
            )
            undoFailedArm(pendingIntent, alarmId, kept)
            recordScheduleIncident(
                alarmId = alarmId,
                fireId = fireId,
                triggerTime = triggerTime,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "SET_ALARM_CLOCK_FAILED_${e.javaClass.simpleName}"
            )
            return kept
        }
        return null
    }

    private fun recordScheduleIncident(
        alarmId: Long,
        fireId: String,
        triggerTime: Long,
        status: String,
        reasonCode: String
    ) {
        alarmIncidentRepository.recordAsync(
            alarmId = alarmId,
            fireId = fireId,
            scheduledAt = triggerTime,
            type = AlarmIncidentEvent.TYPE_SCHEDULE,
            status = status,
            reasonCode = reasonCode,
            source = "AlarmScheduler"
        )
    }

    private suspend fun scheduleSupportingWork(
        alarm: Alarm,
        triggerTime: Long,
        watchdogAt: Long = triggerTime,
        snoozedRing: Boolean = false
    ) {
        // A snooze rings when it said it would, so no light-sleep window may
        // end it early.
        if (snoozedRing) cancelSmartAlarmStart(alarm.id) else scheduleSmartAlarmStart(alarm, triggerTime)
        scheduleHueSunrise(alarm, triggerTime, snoozedRing)
        scheduleFireWatchdog(alarm, watchdogAt)
        scheduleWeatherPrefetch(alarm, triggerTime)
        // Monthly notice and heads-up (#66). Disarms both for anything else,
        // so turning monthly off or switching a reminder off takes them down.
        MonthlyReminderReceiver.sync(context, alarm, triggerTime)
        SkipPlaceReceiver.sync(context, alarm, triggerTime, snoozedRing)
    }

    /**
     * Refreshes the forecast half an hour before the ring (#73, #75), once a
     * network is up. Without it the ringing screen and the spoken announcement
     * only had whatever the dashboard saved the night before, which is too old
     * to show by morning. Nothing is queued when weather is off or no location
     * was ever saved.
     */
    private suspend fun scheduleWeatherPrefetch(alarm: Alarm, triggerTime: Long) {
        val workManager = WorkManager.getInstance(context)
        if (WeatherRepository.queryFor(preferencesManager.getCurrentSettings()) == null) {
            workManager.cancelUniqueWork(WeatherPrefetchWorker.uniqueName(alarm.id))
            return
        }
        val delayMs = (triggerTime - WeatherPrefetchWorker.LEAD_MILLIS - System.currentTimeMillis())
            .coerceAtLeast(0)
        val inputData = Data.Builder()
            .putLong(WeatherPrefetchWorker.KEY_ALARM_ID, alarm.id)
            .putLong(WeatherPrefetchWorker.KEY_TRIGGER_AT, triggerTime)
            .build()
        val workRequest = OneTimeWorkRequestBuilder<WeatherPrefetchWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(inputData)
            .build()
        workManager.enqueueUniqueWork(
            WeatherPrefetchWorker.uniqueName(alarm.id),
            ExistingWorkPolicy.REPLACE,
            workRequest
        )
    }

    /**
     * Enqueue a proactive fire-verification check shortly after the scheduled
     * fire. [FireWatchdogWorker] re-fires the alarm if AlarmManager silently
     * failed to deliver it. The "repeat missed alarms" opt-in is checked at run
     * time by the worker, so toggling the setting needs no rescheduling.
     */
    private fun scheduleFireWatchdog(alarm: Alarm, triggerTime: Long) {
        val workManager = WorkManager.getInstance(context)
        val checkAtMs = triggerTime + FireWatchdogPolicy.WATCHDOG_DELAY_MS
        val delayMs = (checkAtMs - System.currentTimeMillis()).coerceAtLeast(0)
        val inputData = Data.Builder()
            .putLong(FireWatchdogWorker.KEY_ALARM_ID, alarm.id)
            .putLong(FireWatchdogWorker.KEY_SCHEDULED_AT, triggerTime)
            .build()
        val workRequest = OneTimeWorkRequestBuilder<FireWatchdogWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(inputData)
            .build()
        workManager.enqueueUniqueWork(
            FireWatchdogWorker.uniqueName(alarm.id),
            ExistingWorkPolicy.REPLACE,
            workRequest
        )
    }

    private fun scheduleSmartAlarmStart(alarm: Alarm, triggerTime: Long) {
        if (!alarm.smartAlarmEnabled || alarm.smartAlarmWindowMinutes <= 0) {
            cancelSmartAlarmStart(alarm.id)
            return
        }

        // A window that opened for a ring this alarm no longer has.
        SmartAlarmService.stopWatching(context, alarm.id, unlessTarget = triggerTime)
        val windowMs = alarm.smartAlarmWindowMinutes * 60_000L
        val serviceStartTime = triggerTime - windowMs
        val delayMs = (serviceStartTime - System.currentTimeMillis()).coerceAtLeast(0)
        val smartIntent = Intent(context, SmartAlarmService::class.java).apply {
            action = SmartAlarmService.ACTION_START_SMART
            putExtra(SmartAlarmService.EXTRA_ALARM_ID, alarm.id)
            putExtra(SmartAlarmService.EXTRA_TARGET_TIME, triggerTime)
        }
        val smartPending = PendingIntent.getForegroundService(
            context,
            (alarm.id + 50000).toInt(),
            smartIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (delayMs == 0L) {
            // v1.5.1: Android 14+ can refuse startForegroundService() if the
            // scheduler is invoked from a background-restricted path. Fall
            // back to AlarmManager — the service will start when the pending
            // intent fires (one tick later, negligible for a motion-tracking
            // window that's normally 30 min long).
            try {
                context.startForegroundService(smartIntent)
            } catch (_: Exception) {
                try {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + 1_000L,
                        smartPending
                    )
                } catch (fallback: Exception) {
                    android.util.Log.e(
                        "AlarmScheduler",
                        "Smart-alarm immediate fallback failed for alarm ${alarm.id}",
                        fallback
                    )
                }
            }
        } else {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    serviceStartTime,
                    smartPending
                )
            } catch (e: Exception) {
                android.util.Log.e(
                    "AlarmScheduler",
                    "Smart-alarm window registration failed for alarm ${alarm.id}",
                    e
                )
            }
        }
    }

    /**
     * The ramp is anchored to wall-clock time, so a run that starts late
     * picks up where the sunrise should be rather than starting over.
     *
     * Its start rides an exact allow-while-idle alarm rather than delayed
     * work: Doze holds delayed work until a maintenance window, which on a
     * phone asleep overnight can come after the alarm, and the ramp is then
     * skipped (#63). The alarm hands the ramp to expedited work, which Doze
     * runs straight away.
     *
     * A [snoozedRing] too close for a whole ramp gets none. The lights are up
     * by then, and joining the ramp late would drop them to its first step in
     * the middle of the snooze.
     */
    private fun scheduleHueSunrise(alarm: Alarm, triggerTime: Long, snoozedRing: Boolean) {
        val workManager = WorkManager.getInstance(context)
        val workName = HueSunriseWorker.uniqueName(alarm.id)
        if (!alarm.hueEnabled || alarm.huePreWakeMinutes <= 0) {
            cancelSunriseStart(alarm.id)
            workManager.cancelUniqueWork(workName)
            HueSunriseNotifications.cancel(context, alarm.id)
            return
        }

        val rampStart = triggerTime - (alarm.huePreWakeMinutes * 60_000L)
        val now = System.currentTimeMillis()
        if (rampStart <= now) {
            cancelSunriseStart(alarm.id)
            if (snoozedRing) return
            workManager.enqueueUniqueWork(
                workName,
                ExistingWorkPolicy.REPLACE,
                HueSunriseWorker.request(alarm.id, rampStart, triggerTime)
            )
            return
        }

        // A ramp an earlier schedule queued must not run as well.
        workManager.cancelUniqueWork(workName)
        val startIntent = sunriseStartPendingIntent(alarm.id, rampStart, triggerTime)
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, rampStart, startIntent)
        } catch (error: SecurityException) {
            // Exact alarms were taken away. Delayed work may start late, but
            // it is the best there is until they come back.
            android.util.Log.w("AlarmScheduler", "Sunrise start alarm refused for alarm ${alarm.id}", error)
            alarmManager.cancel(startIntent)
            workManager.enqueueUniqueWork(
                workName,
                ExistingWorkPolicy.REPLACE,
                HueSunriseWorker.request(alarm.id, rampStart, triggerTime, delayMillis = rampStart - now)
            )
        }
    }

    private fun sunriseStartPendingIntent(alarmId: Long, rampStart: Long, rampEnd: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            sunriseStartRequestCode(alarmId),
            Intent(context, SunriseStartReceiver::class.java).apply {
                action = SunriseStartReceiver.ACTION_START_SUNRISE
                putExtra(SunriseStartReceiver.EXTRA_ALARM_ID, alarmId)
                putExtra(SunriseStartReceiver.EXTRA_RAMP_START, rampStart)
                putExtra(SunriseStartReceiver.EXTRA_RAMP_END, rampEnd)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun cancelSunriseStart(alarmId: Long) {
        val pending = PendingIntent.getBroadcast(
            context,
            sunriseStartRequestCode(alarmId),
            Intent(context, SunriseStartReceiver::class.java).apply {
                action = SunriseStartReceiver.ACTION_START_SUNRISE
            },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(pending)
        pending.cancel()
    }

    private fun sunriseStartRequestCode(alarmId: Long): Int = (alarmId + 60000).toInt()

    private fun cancelScheduledEntries(alarmId: Long, includeFollowUpWorkers: Boolean = false) {
        val pendingIntent = createPendingIntent(alarmId)
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
        if (DirectBootAlarmCache.removeIfMatches(context, alarmId)) {
            pendingDirectBootRefill = directBootRefillScope.launch {
                refillDirectBootCache(excludingId = alarmId)
            }
        }

        cancelSmartAlarmStart(alarmId)
        MonthlyReminderReceiver.cancel(context, alarmId)
        SkipPlaceReceiver.cancel(context, alarmId)
        cancelSunrise(alarmId)

        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(FireWatchdogWorker.uniqueName(alarmId))
        workManager.cancelUniqueWork(WeatherPrefetchWorker.uniqueName(alarmId))
        if (includeFollowUpWorkers) {
            workManager.cancelUniqueWork(GuardianCountdown.uniqueName(alarmId))
            workManager.cancelUniqueWork("wake_confirm_$alarmId")
            runCatching { WakeConfirmReceiver.cancel(context, alarmId) }
        }
    }

    /** Drops a sunrise that hasn't started and stops one on its way up. */
    private fun cancelSunrise(alarmId: Long) {
        cancelSunriseStart(alarmId)
        WorkManager.getInstance(context).cancelUniqueWork(HueSunriseWorker.uniqueName(alarmId))
        // A cancelled continuation never runs, so nothing else would clear the
        // ongoing "Sunrise in progress" notification.
        HueSunriseNotifications.cancel(context, alarmId)
    }

    private fun cancelSmartAlarmStart(alarmId: Long) {
        SmartAlarmService.stopWatching(context, alarmId)
        val smartIntent = Intent(context, SmartAlarmService::class.java).apply {
            action = SmartAlarmService.ACTION_START_SMART
        }
        val smartPending = PendingIntent.getForegroundService(
            context,
            (alarmId + 50000).toInt(),
            smartIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (smartPending != null) {
            alarmManager.cancel(smartPending)
            smartPending.cancel()
        }
    }

    private fun createPendingIntent(
        alarmId: Long,
        triggerTime: Long = 0L,
        fireId: String = ""
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_FIRE
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_SCHEDULED_AT, triggerTime)
            putExtra(EXTRA_ALARM_FIRE_ID, fireId.ifBlank { AlarmIncidentEvent.fireIdFor(alarmId, triggerTime) })
        }
        return PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Rings [ring] again in a moment, after a restart cut it off or kept it
     * from ringing at all. An exact alarm may start the ring from the
     * background, which work that runs at startup may not. The alarm's own arm
     * and stored time stay as they are.
     */
    fun ringAfterRestart(ring: AlarmRuntimeState.ActiveRingState) {
        val fireId = ring.fireId.ifBlank { AlarmIncidentEvent.fireIdFor(ring.alarmId, ring.scheduledAt) }
        val ringAt = System.currentTimeMillis() + 1_000L
        val operation = PendingIntent.getBroadcast(
            context,
            ring.alarmId.toInt(),
            Intent(context, AlarmReceiver::class.java)
                .setAction(ACTION_RING_AFTER_RESTART)
                .putExtra(EXTRA_ALARM_ID, ring.alarmId)
                .putExtra(EXTRA_SCHEDULED_AT, ring.scheduledAt)
                .putExtra(EXTRA_ALARM_FIRE_ID, fireId)
                .putExtra(AlarmService.EXTRA_WAKE_CONFIRM_REFIRE_COUNT, ring.wakeConfirmRefireCount)
                .putExtra(AlarmService.EXTRA_RING_STARTED_AT, ring.startedAtMillis),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        var reason = "RING_AFTER_RESTART"
        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(ringAt, createShowIntent(ring.alarmId)),
                operation
            )
        } catch (e: SecurityException) {
            android.util.Log.w("AlarmScheduler", "Exact alarms are off, so the ring comes back a little later", e)
            reason = "RING_AFTER_RESTART_INEXACT"
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ringAt, operation)
        }
        recordScheduleIncident(
            alarmId = ring.alarmId,
            fireId = fireId,
            triggerTime = ring.scheduledAt,
            status = AlarmIncidentEvent.STATUS_SUCCEEDED,
            reasonCode = reason
        )
    }

    /**
     * The "tap the alarm icon in the status bar" intent used by AlarmClockInfo.
     * Falls back to an explicit MainActivity launch if the package launch intent
     * is unavailable (e.g., on devices that strip MAIN/LAUNCHER from system rebuilds).
     */
    private fun createShowIntent(alarmId: Long): PendingIntent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setClassName(
                context.packageName,
                "com.sysadmindoc.alarmclock.MainActivity"
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return PendingIntent.getActivity(
            context,
            alarmId.toInt(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
