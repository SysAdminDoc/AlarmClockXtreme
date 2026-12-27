package com.sysadmindoc.alarmclock.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.sysadmindoc.alarmclock.AlarmClockApp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.receiver.SkipNextReceiver
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v1.4.0: Quick Settings tile that shows the next scheduled alarm and
 * skips it with one tap from the system shade.
 *
 * Inactive = no upcoming alarm. Active (bell icon highlighted) = alarm is next.
 * A tap skips through [SkipNextReceiver.skip], the same code the next-alarm
 * notification's action runs.
 */
class SkipNextAlarmTileService : TileService() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val skipping = AtomicBoolean(false)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onDestroy() {
        // The system creates/destroys tile service instances around the QS shade;
        // cancel the scope so in-flight DB reads can't leak. A skip that has
        // started runs to its end anyway.
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        // A second tap before the new time shows would skip the same ring again.
        if (!skipping.compareAndSet(false, true)) return
        scope.launch {
            try {
                // Closing the shade cancels the scope, but never a skip under way.
                withContext(NonCancellable) {
                    val ep = EntryPointAccessors.fromApplication(
                        applicationContext,
                        AlarmClockApp.AppEntryPoint::class.java
                    )
                    ep.alarmRepository().getNextAlarm()?.let { SkipNextReceiver.skip(applicationContext, it.id) }
                }
                refreshTile()
            } finally {
                skipping.set(false)
            }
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
