package com.sysadmindoc.alarmclock.ui.alarmlist

import com.sysadmindoc.alarmclock.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.preferences.isPaused
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.HeldByPause
import com.sysadmindoc.alarmclock.domain.HolidaySkipMarks
import com.sysadmindoc.alarmclock.domain.CalendarSkipMarks
import com.sysadmindoc.alarmclock.domain.CalendarSkipPolicy
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.domain.NextRingChange
import com.sysadmindoc.alarmclock.domain.OneOffRing
import com.sysadmindoc.alarmclock.domain.SkippedOccurrences
import com.sysadmindoc.alarmclock.domain.SnoozeCapPolicy
import com.sysadmindoc.alarmclock.domain.SnoozedAlarmLock
import com.sysadmindoc.alarmclock.domain.SnoozedEarlyDismiss
import com.sysadmindoc.alarmclock.domain.VacationAlarmPolicy
import com.sysadmindoc.alarmclock.receiver.SnoozeCountdownReceiver
import com.sysadmindoc.alarmclock.service.AlarmFireDismissContract
import com.sysadmindoc.alarmclock.service.AlarmRuntimeState
import com.sysadmindoc.alarmclock.service.AlarmService
import com.sysadmindoc.alarmclock.ui.templates.AlarmTemplate
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

enum class AlarmSortOrder { TIME, MANUAL, CREATED, ENABLED_FIRST }

internal fun sortAlarmsForList(alarms: List<Alarm>, sort: AlarmSortOrder): List<Alarm> {
    return when (sort) {
        AlarmSortOrder.TIME -> alarms.sortedBy { it.hour * 60 + it.minute }
        AlarmSortOrder.MANUAL -> alarms.sortedWith(
            compareBy<Alarm> { it.sortOrder }
                .thenBy { it.hour * 60 + it.minute }
                .thenBy { it.id }
        )
        AlarmSortOrder.CREATED -> alarms.sortedByDescending { it.id }
        AlarmSortOrder.ENABLED_FIRST -> alarms.sortedWith(
            compareByDescending<Alarm> { it.isEnabled }
                .thenBy { it.hour * 60 + it.minute }
                .thenBy { it.id }
        )
    }
}

internal fun reorderAlarmIds(
    visibleIds: List<Long>,
    movedId: Long,
    targetId: Long
): List<Long> {
    val fromIndex = visibleIds.indexOf(movedId)
    val targetIndex = visibleIds.indexOf(targetId)
    if (fromIndex == -1 || targetIndex == -1 || fromIndex == targetIndex) {
        return visibleIds
    }
    return visibleIds.toMutableList().apply {
        val moved = removeAt(fromIndex)
        add(targetIndex, moved)
    }
}

private data class SelectionSnapshot(
    val selectedIds: Set<Long>,
    val isSelectionMode: Boolean,
    val undoAlarms: List<Alarm>,
    val selectedGroup: String?,
    val selectedProfile: String?
)

/** A skip that can still be taken back: [message] says what happened. */
data class SkipUndo(
    val alarm: Alarm,
    val eventId: Long,
    val message: String,
    /** A ring that was skipped or done before this one, and stays that way. */
    val doneBefore: java.time.LocalDateTime? = null,
    /** When the snoozed ring this skip ended was due, or 0. */
    val snoozedUntil: Long = 0L,
    val snoozes: Int = 0
)

/** A changed next ring that can still be taken back: [alarm] is the alarm as it was before. */
data class RingChangeUndo(val alarm: Alarm, val message: String)

/** An alarm that rings once at [at], then at [then] again. */
data class OneOffNote(val at: LocalTime, val then: LocalTime)

data class AlarmListUiState(
    /** What the list shows: every alarm, or those in the picked group and profile. */
    val alarms: List<Alarm> = emptyList(),
    /** How many alarms there are, hidden ones included. */
    val totalAlarms: Int = 0,
    val nextAlarm: Alarm? = null,
    val remainingTime: String = "",
    val vacationActive: Boolean = false,
    val sortOrder: AlarmSortOrder = AlarmSortOrder.TIME,
    val is24HourFormat: Boolean = false,
    val groups: List<String> = emptyList(),
    val selectedGroup: String? = null,
    val profiles: List<String> = emptyList(),
    val selectedProfile: String? = null,
    /** What the last delete removed, single or bulk; one Undo restores all of it. */
    val undoAlarms: List<Alarm> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val isSelectionMode: Boolean = false,
    val napDefaultMinutes: Int = 20,
    /** Alarms vacation mode moved past its end, by id. */
    val heldByVacation: Set<Long> = emptySet(),
    /**
     * When "Pause alarms for N days" is active, the moment it expires. 0 when
     * not paused. Without this the list only knew that every trigger was 0, so
     * each card claimed it had to be re-enabled by hand, which is untrue, and
     * the only Resume control was three screens away in Settings.
     */
    val pausedUntilMillis: Long = 0L,
    /** Alarm id to calendar tag, for alarms whose next ring the tag moved. */
    val skipReasons: Map<Long, String> = emptyMap(),
    /** Alarm id to when its snooze ends, for alarms that can be ended early (#84). */
    val snoozedUntil: Map<Long, Long> = emptyMap(),
    /** Alarm id to its changed next ring, for alarms set to ring at one. */
    val oneOffRings: Map<Long, OneOffNote> = emptyMap()
)

@HiltViewModel
class AlarmListViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val calculator: NextAlarmCalculator,
    private val preferencesManager: PreferencesManager,
    private val eventRepository: AlarmEventRepository
) : ViewModel() {

    /** One-shot events for polished list action feedback. */
    private val _feedback = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val feedbackEvents: SharedFlow<String> = _feedback.asSharedFlow()

    private val _sortOrder = MutableStateFlow(AlarmSortOrder.TIME)
    private val _selectedGroup = MutableStateFlow<String?>(null)
    private val _selectedProfile = MutableStateFlow<String?>(null)
    private val _undoAlarms = MutableStateFlow<List<Alarm>>(emptyList())

    // The trigger a calendar tag moved each pending-undo alarm off. The cancel
    // that comes with a delete clears that mark, and Undo puts it back so the
    // card keeps its "Skipped" badge and removing the event still restores it.
    private val undoSkipOrigins = mutableMapOf<Long, Long>()
    private val undoHolidayMarks = mutableMapOf<Long, HolidaySkipMarks.Mark>()

    // The ring a pending-undo alarm had skipped, kept for the same reason.
    private val undoSkippedRings = mutableMapOf<Long, java.time.LocalDateTime>()

    private val _skipUndo = MutableStateFlow<SkipUndo?>(null)
    /** The last skip from the list while it can still be undone. */
    val skipUndo: StateFlow<SkipUndo?> = _skipUndo.asStateFlow()

    private val _ringChange = MutableStateFlow<RingChangeUndo?>(null)
    /** The last "Change only the next ring" while it can still be undone. */
    val ringChange: StateFlow<RingChangeUndo?> = _ringChange.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _isSelectionMode = MutableStateFlow(false)
    private var lastSortCycleMillis = 0L

    // Ticker emits every 30s so the remaining-time countdown stays fresh
    private val ticker = flow {
        while (true) {
            emit(Unit)
            kotlinx.coroutines.delay(30_000L)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Unit)

    val uiState: StateFlow<AlarmListUiState> = combine(
        repository.observeAll().onEach(::dropFiltersWithoutAlarms),
        repository.observeNextAlarm(),
        preferencesManager.settings,
        _sortOrder,
        combine(ticker, _selectedIds, _isSelectionMode, _undoAlarms, combine(_selectedGroup, _selectedProfile) { g, p -> g to p }) { _, sel, mode, undo, gp ->
            SelectionSnapshot(sel, mode, undo, gp.first, gp.second)
        }
    ) { alarms, nextAlarm, settings, sort, snap ->
        // From all alarms, not the filtered ones, so the chips stay put.
        val groups = groupsOf(alarms)
        val profiles = profilesOf(alarms)
        // The last alarm of the picked group can be gone before the filter is.
        val selectedGroup = snap.selectedGroup?.takeIf { it in groups }
        val selectedProfile = snap.selectedProfile?.takeIf { it in profiles }
        val shown = alarms.filter { alarm ->
            (selectedGroup == null || alarm.group.trim() == selectedGroup) &&
                (selectedProfile == null || alarm.profileName.trim() == selectedProfile)
        }
        val sorted = sortAlarmsForList(shown, sort)
        val now = System.currentTimeMillis()

        AlarmListUiState(
            alarms = sorted,
            totalAlarms = alarms.size,
            nextAlarm = nextAlarm,
            remainingTime = if (nextAlarm != null && nextAlarm.nextTriggerTime > 0) {
                calculator.formatRemaining(context, nextAlarm.nextTriggerTime)
            } else "",
            vacationActive = VacationAlarmPolicy.isActive(settings, now),
            sortOrder = sort,
            is24HourFormat = settings.is24HourFormat,
            groups = groups,
            selectedGroup = selectedGroup,
            profiles = profiles,
            selectedProfile = selectedProfile,
            undoAlarms = snap.undoAlarms,
            selectedIds = snap.selectedIds,
            isSelectionMode = snap.isSelectionMode,
            napDefaultMinutes = settings.napDefaultMinutes,
            heldByVacation = alarms
                .filter { VacationAlarmPolicy.isHeldBack(it, settings, now, calculateFrom = calculator::calculate) }
                .mapTo(mutableSetOf()) { it.id },
            pausedUntilMillis = if (settings.isPaused(now)) settings.pauseUntilMillis else 0L,
            skipReasons = alarms.mapNotNull { alarm ->
                listOfNotNull(holidaySkippedBy(alarm), calendarSkipTagOf(alarm))
                    .takeIf { it.isNotEmpty() }
                    ?.let { reasons -> alarm.id to reasons.joinToString(", ") }
            }.toMap(),
            snoozedUntil = alarms.mapNotNull { alarm ->
                SnoozedEarlyDismiss.snoozedUntil(context, alarm.id, now)
                    .takeIf { it > 0L }
                    ?.let { until -> alarm.id to until }
            }.toMap(),
            oneOffRings = alarms.mapNotNull { alarm ->
                oneOffNoteOf(alarm)?.let { note -> alarm.id to note }
            }.toMap()
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AlarmListUiState()
    )

    private fun groupsOf(alarms: List<Alarm>): List<String> =
        alarms.map { it.group.trim() }.filter { it.isNotBlank() }.distinct().sorted()

    private fun profilesOf(alarms: List<Alarm>): List<String> =
        alarms.map { it.profileName.trim() }.filter { it.isNotBlank() }.distinct().sorted()

    /** A filter nothing is in hides every alarm, and has no chip left to clear it with. */
    private fun dropFiltersWithoutAlarms(alarms: List<Alarm>) {
        val groups = groupsOf(alarms)
        val profiles = profilesOf(alarms)
        _selectedGroup.update { picked -> picked?.takeIf { it in groups } }
        _selectedProfile.update { picked -> picked?.takeIf { it in profiles } }
    }

    private fun oneOffNoteOf(alarm: Alarm): OneOffNote? {
        val oneOff = OneOffRing.of(alarm)?.takeIf { it.isNextRingOf(alarm) } ?: return null
        val zone = alarm.schedulingZone(ZoneId.systemDefault())
        // A sunrise alarm's own time is a little different every day.
        val next = calculator.calculate(alarm, oneOff.replaces.plusDays(1).atStartOfDay(zone).minusNanos(1_000_000L))
        val then = if (next > 0L) Instant.ofEpochMilli(next).atZone(zone).toLocalTime() else alarm.time
        return OneOffNote(at = oneOff.at.toLocalTime(), then = then)
    }

    private fun holidaySkippedBy(alarm: Alarm): String? {
        if (!alarm.isEnabled || !alarm.skipOnHolidays) return null
        val mark = HolidaySkipMarks.find(context, alarm.id) ?: return null
        val stored = alarm.nextTriggerTime
        return mark.holiday.takeIf { stored == 0L || stored > mark.origin }
    }

    private fun calendarSkipTagOf(alarm: Alarm): String? {
        if (!alarm.isEnabled) return null
        val tag = alarm.skipCalendarTag.trim()
        if (!CalendarSkipPolicy.isActive(tag)) return null
        val origin = CalendarSkipMarks.origin(context, alarm.id) ?: return null
        val stored = alarm.nextTriggerTime
        return tag.takeIf { stored == 0L || stored > origin }
    }

    init {
        viewModelScope.launch {
            kotlinx.coroutines.delay(3000)
            val prefs = context.getSharedPreferences("snooze_suggest", android.content.Context.MODE_PRIVATE)
            val lastSuggestDay = prefs.getString("last_suggest_day", "")
            val today = java.time.LocalDate.now().toString()
            if (lastSuggestDay == today) return@launch
            val alarms = repository.getAll()
            for (alarm in alarms.filter { it.isEnabled }) {
                val avg = eventRepository.avgSnoozeCountForAlarm(alarm.id) ?: continue
                if (avg >= 3.0) {
                    val label = alarm.historyTitle(preferencesManager.getCachedSettings().is24HourFormat)
                    emitFeedback(
                        context.resources.getQuantityString(
                            R.plurals.alarmlist_feedback_snooze_habit,
                            avg.toInt(),
                            label,
                            avg.toInt()
                        )
                    )
                    prefs.edit().putString("last_suggest_day", today).apply()
                    break
                }
            }
        }
    }

    fun cycleSortOrder() {
        val now = System.currentTimeMillis()
        if (now - lastSortCycleMillis < 1_200L) return
        lastSortCycleMillis = now
        _sortOrder.value = when (_sortOrder.value) {
            AlarmSortOrder.TIME -> AlarmSortOrder.MANUAL
            AlarmSortOrder.MANUAL -> AlarmSortOrder.CREATED
            AlarmSortOrder.CREATED -> AlarmSortOrder.ENABLED_FIRST
            AlarmSortOrder.ENABLED_FIRST -> AlarmSortOrder.TIME
        }
    }

    fun moveAlarm(
        movedAlarmId: Long,
        targetAlarmId: Long,
        visibleAlarmIds: List<Long>
    ) {
        val reorderedIds = reorderAlarmIds(visibleAlarmIds, movedAlarmId, targetAlarmId)
        if (reorderedIds == visibleAlarmIds) return
        _sortOrder.value = AlarmSortOrder.MANUAL
        viewModelScope.launch {
            repository.updateSortOrders(reorderedIds)
            emitFeedback(context.getString(R.string.alarmlist_feedback_manual_order_saved))
        }
    }

    fun selectGroup(group: String?) {
        _selectedGroup.value = group
    }

    fun selectProfile(profile: String?) {
        _selectedProfile.value = profile
    }

    private val _alarmStats = MutableStateFlow<AlarmEventRepository.PerAlarmStats?>(null)
    val alarmStats: StateFlow<AlarmEventRepository.PerAlarmStats?> = _alarmStats.asStateFlow()

    fun loadAlarmStats(alarmId: Long) {
        viewModelScope.launch {
            _alarmStats.value = eventRepository.getPerAlarmStats(alarmId)
        }
    }

    fun clearAlarmStats() {
        _alarmStats.value = null
    }

    // -- Multi-select --

    fun toggleSelection(alarmId: Long) {
        val current = _selectedIds.value
        _selectedIds.value = if (alarmId in current) current - alarmId else current + alarmId
        _isSelectionMode.value = _selectedIds.value.isNotEmpty()
    }

    fun selectMany(alarmIds: Set<Long>) {
        _selectedIds.value = alarmIds
        _isSelectionMode.value = _selectedIds.value.isNotEmpty()
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
        _isSelectionMode.value = false
    }

    fun deleteSelected() {
        // Taken and cleared before anything suspends, so a second tap on the
        // still-visible Delete finds nothing left to delete.
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            var refusal: Int? = null
            val deleted = ids.mapNotNull { id ->
                val alarm = repository.getById(id)
                alarm?.let(::deleteRefusal)?.let {
                    refusal = it
                    return@mapNotNull null
                }
                rememberSkipOrigin(id)
                scheduler.cancel(id)
                alarm?.also {
                    repository.delete(it)
                    endRing(it.id)
                }
            }
            scheduler.syncBedtimeDndRule()
            refusal?.let { emitFeedback(context.getString(it)) }
            if (deleted.isNotEmpty()) {
                _undoAlarms.update { pending -> pending + deleted.filter { a -> pending.none { it.id == a.id } } }
            }
        }
    }

    fun enableSelected() {
        viewModelScope.launch {
            var enabledCount = 0
            _selectedIds.value.forEach { id ->
                val alarm = repository.getById(id) ?: return@forEach
                if (!alarm.isEnabled) {
                    val nextTrigger = calculator.calculate(alarm)
                    repository.setEnabled(id, enabled = true, nextTrigger = nextTrigger)
                    scheduler.schedule(alarm.copy(isEnabled = true, nextTriggerTime = nextTrigger))
                    enabledCount += 1
                }
            }
            clearSelection()
            if (enabledCount > 0) {
                emitFeedback(
                    context.resources.getQuantityString(
                        R.plurals.alarmlist_feedback_alarms_enabled,
                        enabledCount,
                        enabledCount
                    )
                )
            }
        }
    }

    fun disableSelected() {
        viewModelScope.launch {
            val ids = _selectedIds.value.filter { id ->
                val alarm = repository.getById(id)
                alarm == null || !SnoozedAlarmLock.isLocked(context, alarm)
            }
            val refused = ids.size < _selectedIds.value.size
            ids.forEach { id ->
                repository.setEnabled(id, enabled = false, nextTrigger = 0)
                scheduler.cancel(id)
            }
            scheduler.syncBedtimeDndRule()
            clearSelection()
            if (refused) refuseSnoozedChallenge()
            if (ids.isNotEmpty()) {
                emitFeedback(
                    context.resources.getQuantityString(
                        R.plurals.alarmlist_feedback_alarms_paused,
                        ids.size,
                        ids.size
                    )
                )
            }
        }
    }

    /** Ends a "Pause alarms for N days" window early and re-arms everything. */
    fun resumeAlarms() {
        viewModelScope.launch {
            preferencesManager.update { it.copy(pauseUntilMillis = 0L) }
            scheduler.rescheduleAll(forceRecalculate = true)
        }
    }

    fun toggleAlarm(alarm: Alarm) {
        viewModelScope.launch {
            val newEnabled = !alarm.isEnabled
            if (newEnabled) {
                val nextTrigger = calculator.calculate(alarm)
                repository.setEnabled(alarm.id, enabled = true, nextTrigger = nextTrigger)
                scheduler.schedule(alarm.copy(isEnabled = true, nextTriggerTime = nextTrigger))
                val row = repository.getById(alarm.id)
                val oneOff = row?.takeIf { OneOffRing.of(it)?.isNextRingOf(it) == true }
                val armed = oneOff != null || row?.nextTriggerTime == nextTrigger
                emitFeedback(
                    waitsForPauseFeedback(armed, alarm.id)
                        ?: context.getString(
                            R.string.alarmlist_feedback_enabled_for,
                            formatFeedbackTime(oneOff?.nextTriggerTime ?: nextTrigger)
                        )
                )
            } else {
                if (SnoozedAlarmLock.isLocked(context, alarm)) {
                    refuseSnoozedChallenge()
                    return@launch
                }
                lockedMinutesBefore(alarm)?.let { minutesUntilFire ->
                    emitFeedback(context.getString(R.string.alarmlist_feedback_locked, minutesUntilFire))
                    return@launch
                }
                disableAlarm(alarm)
            }
        }
    }

    /** Minutes until [alarm] rings while the cancellation lock is on for it, or null. */
    private fun lockedMinutesBefore(alarm: Alarm): Int? {
        val lockMinutes = preferencesManager.getCachedSettings().cancellationLockMinutes
        if (lockMinutes <= 0 || alarm.nextTriggerTime <= 0) return null
        val minutesUntilFire = (alarm.nextTriggerTime - System.currentTimeMillis()) / 60_000
        return minutesUntilFire.toInt().takeIf { minutesUntilFire in 0..lockMinutes }
    }

    /** "Change only the next ring": it rings once at [time], then at its normal times again. */
    fun changeNextRing(alarm: Alarm, time: LocalTime) = withUnlockedNextRing(alarm) { current ->
        when (scheduler.changeNextRing(current, time)) {
            NextRingChange.CHANGED -> _ringChange.value = RingChangeUndo(
                alarm = current,
                message = nextRingFeedback(
                    alarm.id, R.string.alarmlist_feedback_one_off_set, R.string.alarmlist_feedback_one_off_refused
                )
            )
            NextRingChange.NORMAL -> emitFeedback(backToNormalFeedback(alarm.id))
            NextRingChange.PASSED -> emitFeedback(context.getString(R.string.alarmlist_feedback_one_off_passed))
            NextRingChange.REFUSED -> emitFeedback(context.getString(R.string.alarmlist_feedback_one_off_refused))
        }
    }

    /** The card's Undo: the alarm rings at its normal time next. */
    fun undoNextRingChange(alarm: Alarm) = withUnlockedNextRing(alarm) { current ->
        scheduler.restoreNextRing(current.withoutOneOffRing())
        emitFeedback(backToNormalFeedback(alarm.id))
    }

    private suspend fun backToNormalFeedback(alarmId: Long): String = nextRingFeedback(
        alarmId, R.string.alarmlist_feedback_one_off_undone, R.string.alarmlist_feedback_one_off_undone_plain
    )

    /** Changing when an alarm rings next follows the rules for switching it off. */
    private fun withUnlockedNextRing(alarm: Alarm, change: suspend (Alarm) -> Unit) {
        viewModelScope.launch {
            val current = repository.getById(alarm.id) ?: return@launch
            if (SnoozedAlarmLock.isLocked(context, current)) {
                refuseSnoozedChallenge()
                return@launch
            }
            val lockedMinutes = lockedMinutesBefore(current)
            if (lockedMinutes != null) {
                emitFeedback(context.getString(R.string.alarmlist_feedback_locked_change, lockedMinutes))
            } else {
                change(current)
            }
        }
    }

    /** Takes back the change just made. Does nothing once the alarm is off, gone or has rung. */
    fun undoRingChange(undo: RingChangeUndo) {
        ringChangeShown(undo)
        viewModelScope.launch {
            val current = repository.getById(undo.alarm.id) ?: return@launch
            if (OneOffRing.of(current)?.isNextRingOf(current) != true) return@launch
            scheduler.restoreNextRing(
                current.copy(
                    oneOffRingAt = undo.alarm.oneOffRingAt,
                    oneOffReplacesDate = undo.alarm.oneOffReplacesDate
                )
            )
        }
    }

    /** The offer to undo went away. A newer change's offer stays. */
    fun ringChangeShown(undo: RingChangeUndo) {
        _ringChange.compareAndSet(undo, null)
    }

    fun forceDisableAlarm(alarm: Alarm) {
        viewModelScope.launch {
            // Overrides the cancellation lock, never the challenge.
            if (SnoozedAlarmLock.isLocked(context, alarm)) {
                refuseSnoozedChallenge()
                return@launch
            }
            disableAlarm(alarm)
            emitFeedback(context.getString(R.string.alarmlist_feedback_lock_overridden))
        }
    }

    private suspend fun disableAlarm(alarm: Alarm) {
        repository.setEnabled(alarm.id, enabled = false, nextTrigger = 0)
        scheduler.cancel(alarm.id)
        scheduler.syncBedtimeDndRule()
        emitFeedback(context.getString(R.string.alarmlist_feedback_alarm_paused))
    }

    /** False when the delete was refused, so a swiped card can settle back. */
    fun deleteAlarm(alarm: Alarm): Boolean {
        deleteRefusal(alarm)?.let {
            emitFeedback(context.getString(it))
            return false
        }
        viewModelScope.launch {
            rememberSkipOrigin(alarm.id)
            scheduler.cancel(alarm.id)
            repository.delete(alarm)
            endRing(alarm.id)
            scheduler.syncBedtimeDndRule()
            // Added to a still-pending undo rather than replacing it, so an
            // earlier delete whose snackbar was cut short stays restorable. A
            // repeated delete of the same alarm (a double swipe) adds it once.
            _undoAlarms.update { pending -> if (pending.any { it.id == alarm.id }) pending else pending + alarm }
        }
        return true
    }

    /** Why [alarm] can't be deleted now, or null. Deleting would end a snoozed or ringing one without its challenge. */
    private fun deleteRefusal(alarm: Alarm): Int? = when {
        SnoozedAlarmLock.isLocked(context, alarm) -> R.string.snoozed_challenge_refused
        ringOf(alarm.id) != null && SnoozeCapPolicy.hasDismissGate(alarm) -> R.string.ringing_challenge_refused
        else -> null
    }

    private fun ringOf(alarmId: Long) =
        AlarmService.activeAlarm.get()?.takeIf { it.alarmId == alarmId && !it.isTestRun }

    /** Split screen can show the list beside the ring. The ringing screen has nothing to show once its alarm is gone. */
    private fun endRing(alarmId: Long) {
        val ring = ringOf(alarmId) ?: return
        runCatching {
            AlarmFireDismissContract.deliver(
                context,
                AlarmFireDismissContract.dismissServiceIntent(context, ring.alarmId, ring.scheduledAt, ring.fireId)
            )
        }.onFailure { android.util.Log.w("AlarmListViewModel", "Couldn't end the ring of deleted alarm $alarmId", it) }
    }

    /** A second delete of the same alarm finds the mark gone and keeps the first one's. */
    private fun rememberSkipOrigin(alarmId: Long) {
        CalendarSkipMarks.origin(context, alarmId)?.let { undoSkipOrigins[alarmId] = it }
        HolidaySkipMarks.find(context, alarmId)?.let { undoHolidayMarks[alarmId] = it }
        SkippedOccurrences.find(context, alarmId)?.let { undoSkippedRings[alarmId] = it }
    }

    /** Restores everything the last delete removed. A second call finds nothing to restore. */
    fun undoDelete() {
        val alarms = _undoAlarms.value
        if (alarms.isEmpty()) return
        _undoAlarms.value = emptyList()
        val skipOrigins = undoSkipOrigins.toMap()
        undoSkipOrigins.clear()
        val holidayMarks = undoHolidayMarks.toMap()
        undoHolidayMarks.clear()
        val skippedRings = undoSkippedRings.toMap()
        undoSkippedRings.clear()
        viewModelScope.launch {
            alarms.forEach { alarm ->
                // The ids are still set, so the REPLACE insert brings each alarm back under its old id.
                val restored = alarm.copy(id = repository.save(alarm))
                skippedRings[alarm.id]?.let { SkippedOccurrences.set(context, restored.id, it) }
                if (restored.isEnabled) {
                    if (restored.nextTriggerTime > System.currentTimeMillis()) {
                        scheduler.scheduleAt(restored, restored.nextTriggerTime)
                        // The stored trigger is still the one the calendar
                        // moved it to, so the mark of where it came from holds.
                        skipOrigins[alarm.id]?.let { CalendarSkipMarks.set(context, restored.id, it) }
                        holidayMarks[alarm.id]?.let { HolidaySkipMarks.set(context, restored.id, it) }
                    } else {
                        scheduler.schedule(restored)
                    }
                }
            }
            scheduler.syncBedtimeDndRule()
        }
    }

    fun confirmDelete() {
        _undoAlarms.value = emptyList()
        undoSkipOrigins.clear()
        undoHolidayMarks.clear()
        undoSkippedRings.clear()
    }

    /**
     * Duplicate an alarm with a new ID, same settings, enabled by default.
     */
    fun duplicateAlarm(alarm: Alarm) {
        viewModelScope.launch {
            val duplicate = alarm.copy(
                id = 0,
                label = if (alarm.label.isBlank()) {
                    context.getString(R.string.alarmlist_copy)
                } else {
                    context.getString(R.string.alarmlist_copy_of, alarm.label)
                },
                isEnabled = true,
                createdAt = System.currentTimeMillis(),
                nextTriggerTime = 0,
                sortOrder = 0,
                pausedUntilMillis = 0L
            ).withoutOneOffRing()
            val id = repository.save(duplicate)
            val saved = duplicate.copy(id = id)
            val nextTrigger = calculator.calculate(saved)
            repository.updateNextTrigger(id, nextTrigger)
            scheduler.schedule(saved.copy(nextTriggerTime = nextTrigger))
            emitFeedback(
                if (duplicate.label.isBlank()) {
                    context.getString(R.string.alarmlist_feedback_duplicated)
                } else {
                    context.getString(R.string.alarmlist_feedback_duplicated_named, duplicate.label)
                }
            )
        }
    }

    /**
     * Create a quick alarm X minutes from now.
     * One-shot, no repeat, default settings.
     */
    fun createQuickAlarm(minutesFromNow: Int) {
        viewModelScope.launch {
            val triggerTime = System.currentTimeMillis() + (minutesFromNow * 60 * 1000L)
            val instant = Instant.ofEpochMilli(triggerTime)
            val localTime = instant.atZone(ZoneId.systemDefault()).toLocalTime()

            // Settings > Defaults says it is "the behavior new alarms start
            // with", and a quick alarm is a new alarm.
            val defaults = preferencesManager.getCurrentSettings()
            val alarm = Alarm(
                hour = localTime.hour,
                minute = localTime.minute,
                label = context.getString(R.string.alarmlist_quick_alarm_label, minutesFromNow),
                isEnabled = true,
                repeatDays = emptySet(),
                snoozeDurationMinutes = defaults.defaultSnoozeDuration,
                gradualVolumeSeconds = defaults.defaultGradualVolume,
                nextTriggerTime = triggerTime
            )

            val id = repository.save(alarm)
            val armed = scheduler.scheduleAt(alarm.copy(id = id), triggerTime)
            emitFeedback(
                waitsForPauseFeedback(armed, id)
                    ?: context.getString(R.string.alarmlist_feedback_quick_alarm_set, formatFeedbackTime(triggerTime))
            )
        }
    }

    /**
     * Create an alarm from a predefined template.
     * Templates with hour=0 are treated as relative timers (minute field = minutes from now).
     */
    fun createFromTemplate(template: AlarmTemplate) {
        viewModelScope.launch {
            val isRelative = template.hour == 0 && template.minute > 0 && template.repeatDays.isEmpty()
            val templateName = context.getString(template.nameRes)

            // No defaults seeding here: a template states its own snooze,
            // gradual volume and vibration, which is the point of picking one.
            val alarm = if (isRelative) {
                val triggerTime = System.currentTimeMillis() + (template.minute * 60 * 1000L)
                val instant = Instant.ofEpochMilli(triggerTime)
                val localTime = instant.atZone(ZoneId.systemDefault()).toLocalTime()
                Alarm(
                    hour = localTime.hour,
                    minute = localTime.minute,
                    label = templateName,
                    isEnabled = true,
                    repeatDays = emptySet(),
                    gradualVolumeSeconds = template.gradualVolumeSeconds,
                    vibrationEnabled = template.vibrationEnabled,
                    vibrationIntensity = template.vibrationIntensity,
                    snoozeDurationMinutes = template.snoozeDurationMinutes,
                    challengeType = template.challengeType,
                    nextTriggerTime = triggerTime
                )
            } else {
                Alarm(
                    hour = template.hour,
                    minute = template.minute,
                    label = templateName,
                    isEnabled = true,
                    repeatDays = template.repeatDays,
                    gradualVolumeSeconds = template.gradualVolumeSeconds,
                    vibrationEnabled = template.vibrationEnabled,
                    vibrationIntensity = template.vibrationIntensity,
                    snoozeDurationMinutes = template.snoozeDurationMinutes,
                    challengeType = template.challengeType
                )
            }

            val id = repository.save(alarm)
            val saved = alarm.copy(id = id)
            val armed = if (isRelative) {
                scheduler.scheduleAt(saved, saved.nextTriggerTime)
            } else {
                scheduler.schedule(saved)
                true
            }
            emitFeedback(
                waitsForPauseFeedback(armed, id) ?: if (isRelative) {
                    context.resources.getQuantityString(
                        R.plurals.alarmlist_template_starts_in,
                        template.minute,
                        templateName,
                        template.minute
                    )
                } else {
                    context.getString(
                        R.string.alarmlist_template_scheduled_for,
                        templateName,
                        formatTemplateTime(template)
                    )
                }
            )
        }
    }

    /**
     * Skip the next occurrence of a repeating alarm: it moves on to its next
     * ring that no holiday, vacation or tagged day rules out. [undoSkip] takes
     * it back.
     */
    fun skipNextOccurrence(alarm: Alarm) {
        if (!alarm.isRecurringSchedule) return
        if (alarm.nextTriggerTime <= 0L) return // No scheduled occurrence to skip
        if (SnoozedAlarmLock.isLocked(context, alarm)) {
            refuseSnoozedChallenge()
            return
        }
        viewModelScope.launch {
            // Record skip event
            val eventId = eventRepository.record(
                AlarmEvent(
                    alarmId = alarm.id,
                    alarmLabel = alarm.label,
                    scheduledTime = alarm.nextTriggerTime,
                    firedAt = System.currentTimeMillis(),
                    action = AlarmEvent.ACTION_SKIPPED,
                    actionAt = System.currentTimeMillis(),
                    dayOfWeek = java.time.Instant.ofEpochMilli(alarm.nextTriggerTime)
                        .atZone(java.time.ZoneId.systemDefault()).dayOfWeek.value
                )
            )

            val doneBefore = SkippedOccurrences.find(context, alarm.id)
            val snoozedUntil = AlarmRuntimeState.snoozedUntil(context, alarm.id)
                .takeIf { it > System.currentTimeMillis() } ?: 0L
            val snoozes = AlarmRuntimeState.snoozeCount(context, alarm.id)

            // Cancel current and schedule the next allowed one (preserve any pending wake-up check)
            scheduler.cancel(alarm.id, keepFollowUps = true)
            scheduler.schedule(alarm, notBeforeMillis = scheduler.markSkipped(alarm))

            val backOn = repository.getById(alarm.id)?.nextTriggerTime ?: 0L
            _skipUndo.value = SkipUndo(
                alarm = alarm,
                eventId = eventId,
                message = if (backOn > 0L) {
                    skippedNextFeedback(
                        context,
                        Instant.ofEpochMilli(backOn).atZone(ZoneId.systemDefault()),
                        preferencesManager.getCachedSettings().is24HourFormat
                    )
                } else {
                    context.getString(R.string.stats_action_skipped)
                },
                doneBefore = doneBefore,
                snoozedUntil = snoozedUntil,
                snoozes = snoozes
            )
        }
    }

    /** Puts the skipped ring back. Does nothing once the alarm is off or gone. */
    fun undoSkip(undo: SkipUndo) {
        skipUndoShown(undo)
        viewModelScope.launch {
            val current = repository.getById(undo.alarm.id)?.takeIf { it.isEnabled } ?: return@launch
            SkippedOccurrences.clear(context, current.id)
            undo.doneBefore?.let { SkippedOccurrences.set(context, current.id, it) }
            if (undo.snoozedUntil > 0L) {
                snoozeAgain(current, undo)
            } else {
                // The skipped ring may have been a changed one.
                scheduler.restoreNextRing(
                    current.copy(
                        oneOffRingAt = undo.alarm.oneOffRingAt,
                        oneOffReplacesDate = undo.alarm.oneOffReplacesDate
                    )
                )
            }
            eventRepository.delete(undo.eventId)
        }
    }

    private suspend fun snoozeAgain(alarm: Alarm, undo: SkipUndo) {
        AlarmRuntimeState.rememberOccurrence(context, alarm.id, undo.snoozedUntil)
        AlarmRuntimeState.setSnoozeCount(context, alarm.id, undo.snoozes)
        if (!scheduler.scheduleSnoozeAt(alarm, undo.snoozedUntil)) return
        SnoozeCountdownReceiver.schedule(
            context = context,
            startAtMillis = System.currentTimeMillis(),
            endAtMillis = undo.snoozedUntil,
            alarmId = alarm.id,
            is24Hour = preferencesManager.getCachedSettings().is24HourFormat
        )
    }

    /** The offer to undo went away. A newer skip's offer stays. */
    fun skipUndoShown(undo: SkipUndo) {
        _skipUndo.compareAndSet(undo, null)
    }

    /**
     * Holds one repeating alarm back until [resumeOn]: it rings again at its
     * first occurrence from the start of that day. Replaces a pause it had.
     */
    fun pauseAlarmUntil(alarm: Alarm, resumeOn: java.time.LocalDate) {
        if (!alarm.isRecurringSchedule) return
        val resumeAt = resumeOn.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (resumeAt <= System.currentTimeMillis()) return
        if (SnoozedAlarmLock.isLocked(context, alarm)) {
            refuseSnoozedChallenge()
            return
        }
        viewModelScope.launch {
            repository.updatePausedUntil(alarm.id, resumeAt)
            scheduler.schedule(alarm.copy(pausedUntilMillis = resumeAt))
            emitFeedback(
                nextRingFeedback(alarm.id, R.string.alarmlist_feedback_paused_until_date, R.string.alarmlist_paused)
            )
        }
    }

    /** Ends an alarm's own pause, so it rings at its next occurrence again. */
    fun endAlarmPause(alarm: Alarm) {
        if (!alarm.isPausedAt()) return
        viewModelScope.launch {
            repository.updatePausedUntil(alarm.id, 0L)
            scheduler.schedule(alarm.copy(pausedUntilMillis = 0L))
            emitFeedback(
                nextRingFeedback(alarm.id, R.string.alarmlist_feedback_pause_ended, R.string.alarmlist_feedback_pause_ended_plain)
            )
        }
    }

    /** [resId] filled with the alarm's stored next ring, or [withoutRingResId] when none is set. */
    private suspend fun nextRingFeedback(
        alarmId: Long,
        @androidx.annotation.StringRes resId: Int,
        @androidx.annotation.StringRes withoutRingResId: Int
    ): String {
        val nextRing = repository.getById(alarmId)?.nextTriggerTime ?: 0L
        if (nextRing <= 0L) return context.getString(withoutRingResId)
        return dateTimeFeedback(
            context,
            resId,
            Instant.ofEpochMilli(nextRing).atZone(ZoneId.systemDefault()),
            preferencesManager.getCachedSettings().is24HourFormat
        )
    }

    /** A snoozed alarm that needs a challenge only stops through it (#67). */
    private fun refuseSnoozedChallenge() {
        emitFeedback(context.getString(R.string.snoozed_challenge_refused))
    }

    private fun emitFeedback(message: String) {
        _feedback.tryEmit(message)
    }

    /**
     * "Pause alarms" holds a new quick alarm back too, and it rings at its
     * clock time on the first day after the pause. One with a date inside the
     * pause has no such day. Says so, or null when the alarm was armed for the
     * time asked.
     */
    private suspend fun waitsForPauseFeedback(armed: Boolean, alarmId: Long): String? {
        if (armed || !preferencesManager.getCurrentSettings().isPaused()) return null
        val firstRing = repository.getById(alarmId)?.nextTriggerTime ?: 0L
        if (firstRing <= 0L) {
            return context.getString(R.string.alarmlist_feedback_held_by_pause)
                .takeIf { HeldByPause.dueAt(context, alarmId) > 0L }
        }
        return dateTimeFeedback(
            context,
            R.string.alarmlist_feedback_waits_for_pause,
            Instant.ofEpochMilli(firstRing).atZone(ZoneId.systemDefault()),
            preferencesManager.getCachedSettings().is24HourFormat
        )
    }

    private fun formatFeedbackTime(triggerTime: Long): String = AlarmTimeFormatter.format(
        triggerTime,
        preferencesManager.getCachedSettings().is24HourFormat
    )

    private fun formatTemplateTime(template: AlarmTemplate): String {
        return Instant.ofEpochMilli(
            System.currentTimeMillis()
        ).atZone(ZoneId.systemDefault()).withHour(template.hour).withMinute(template.minute)
            .withSecond(0)
            .withNano(0)
            .format(
                AlarmTimeFormatter.formatter(
                    preferencesManager.getCachedSettings().is24HourFormat
                )
            )
    }
}

/** "Skipped the next one. Back on Tue, Dec 23 at 7:00 AM", in the phone's language. */
/** What an alarm without a name is called in its history and the snooze tip: its time. */
internal fun Alarm.historyTitle(is24Hour: Boolean): String =
    label.ifBlank { AlarmTimeFormatter.format(hour, minute, is24Hour) }

internal fun skippedNextFeedback(
    context: android.content.Context,
    backOn: java.time.ZonedDateTime,
    is24Hour: Boolean
): String = dateTimeFeedback(context, R.string.alarmlist_feedback_skipped_next, backOn, is24Hour)

/** Fills a feedback string whose first argument is the day and second the time of [at]. */
internal fun dateTimeFeedback(
    context: android.content.Context,
    @androidx.annotation.StringRes resId: Int,
    at: java.time.ZonedDateTime,
    is24Hour: Boolean
): String {
    val locale = java.util.Locale.getDefault()
    val date = at.format(
        DateTimeFormatter.ofPattern(AlarmTimeFormatter.bestPattern("EEEMMMd", "EEE, MMM d", locale), locale)
    )
    val time = at.format(DateTimeFormatter.ofPattern(AlarmTimeFormatter.pattern(is24Hour), locale))
    return context.getString(resId, date, time)
}
