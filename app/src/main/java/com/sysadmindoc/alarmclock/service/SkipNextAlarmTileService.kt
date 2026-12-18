package com.sysadmindoc.alarmclock.service

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.receiver.SkipNextReceiver
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * v1.4.0: Quick Settings tile that shows the next scheduled alarm and
 * skips it with one tap from the system shade.
 *
 * Inactive = no upcoming alarm. Active (bell icon highlighted) = alarm is next.
 * Tap delegates the skip logic to [SkipNextReceiver] so skip/dismiss semantics
 * stay consistent with the persistent next-alarm notification action.
 */
class SkipNextAlarmTileService : TileService() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onDestroy() {
        // The system creates/destroys tile service instances around the QS shade;
        // cancel the scope so in-flight DB reads (onClick/refreshTile) can't leak.
        // Cancel here rather than in onStopListening so a skip started on tap
        // isn't killed when the shade closes mid-broadcast.
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val ep = EntryPointAccessors.fromApplication(
                applicationContext,
                AlarmClockApp.AppEntryPoint::class.java
            )
            val next = ep.alarmRepository().getNextAlarm() ?: return@launch
            // Route through SkipNextReceiver so skip semantics stay identical to
            // the persistent notification path (records event, recomputes next
            // occurrence for repeating, disables one-shot).
            val skip = Intent(applicationContext, SkipNextReceiver::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, next.id)
            }
            applicationContext.sendBroadcast(skip)
            // v1.5.1: Refresh twice — once immediately (optimistic "skipped"
            // state) and once after the broadcast has realistically
            // propagated through SkipNextReceiver -> repository -> DAO.
            // Without the second refresh the tile shows the pre-skip time
            // until the user next swipes the shade.
            refreshTile()
            delay(600L)
            refreshTile()
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        scope.launch {
            val ep = EntryPointAccessors.fromApplication(
                applicationContext,
                AlarmClockApp.AppEntryPoint::class.java
            )
            val next = ep.alarmRepository().getNextAlarm()
            // One read, two settings. The tile used to take the clock format
            // from DateFormat.is24HourFormat, which is the platform setting,
            // not the app's own toggle. Those disagree by default: the app's
            // is24HourFormat starts false and is never seeded from the system.
            val settings = ep.preferencesManager().getCurrentSettings()
            val hideLabel = settings.hideAlarmLabelsOnPublicSurfaces
            val label: String
            val subtitleCandidate: String?
            val state: Int
            if (next == null || next.nextTriggerTime <= 0L) {
                label = getString(R.string.tile_no_alarm)
                subtitleCandidate = getString(R.string.tile_tap_to_recheck)
                state = Tile.STATE_INACTIVE
            } else {
                val time = LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(next.nextTriggerTime),
                    ZoneId.systemDefault()
                )
                val timeLabel = time.format(
                    DateTimeFormatter.ofPattern(
                        AlarmTimeFormatter.dateTimePattern("EEE", "EEE ", settings.is24HourFormat)
                    )
                )
                label = getString(R.string.tile_skip, timeLabel)
                subtitleCandidate = AlarmPublicText.quickSettingsSubtitle(applicationContext, next.label, hideLabel)
                state = Tile.STATE_ACTIVE
            }

            tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_alarm)
            tile.label = label
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = subtitleCandidate
            }
            tile.state = state
            tile.updateTile()
        }
    }
}
