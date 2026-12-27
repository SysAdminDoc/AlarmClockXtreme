package com.sysadmindoc.alarmclock.ui.timer

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What a finished timer opens over the lock screen, the timer's version of the
 * alarm's ringing screen. Stop and Restart do what the notification's buttons
 * do and need no unlock. The screen closes once nothing is ringing, whether
 * that came from here, the notification or the auto-silence.
 */
class TimerFinishedActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The manifest covers API 27+; API 26 only knows the window flags.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        // A lock screen times out in seconds; the timer rings for minutes.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Closes as soon as nothing rings, opened late included. Kept out of
        // the composition so it doesn't wait on a frame.
        lifecycleScope.launch {
            TimerAlarmService.finished.first { it.isEmpty() }
            finish()
        }

        setContent {
            AlarmClockXtremeTheme {
                val alerts by TimerAlarmService.finished.collectAsStateWithLifecycle()
                TimerFinishedScreen(
                    alerts = alerts,
                    onStop = ::stopAll,
                    onRestart = ::restart
                )
            }
        }
    }

    internal fun stopAll() {
        sendToService(
            Intent(this, TimerAlarmService::class.java)
                .setAction(TimerAlarmService.ACTION_DISMISS_ALL)
        )
        finish()
    }

    internal fun restart(timerId: Int) {
        // The screen stays while another timer still rings; the service
        // empties the list after the last one and that closes it.
        sendToService(
            Intent(this, TimerAlarmService::class.java)
                .setAction(TimerAlarmService.ACTION_RESTART)
                .putExtra(TimerAlarmService.EXTRA_TIMER_ID, timerId)
        )
    }

    // The service is in the foreground while a timer rings and so is this
    // screen, so a plain start is allowed.
    private fun sendToService(intent: Intent) {
        runCatching { startService(intent) }
            .onFailure { Log.w(TAG, "Could not reach the timer alert service", it) }
    }

    private companion object {
        const val TAG = "TimerFinishedActivity"
    }
}

@Composable
internal fun TimerFinishedScreen(
    alerts: List<TimerAlert>,
    onStop: () -> Unit,
    onRestart: (Int) -> Unit
) {
    val context = LocalContext.current
    // The same two Restart buttons the notification has room for.
    val restartable = alerts.takeLast(2)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Large text or a short screen scrolls this part, never the buttons.
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Filled.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(72.dp)
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    text = stringResource(R.string.notif_timer_finished_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = finishedTimersText(context, alerts),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onStop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
            ) {
                Text(
                    text = stringResource(R.string.notif_timer_stop_action),
                    style = MaterialTheme.typography.titleLarge
                )
            }
            restartable.forEach { alert ->
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { onRestart(alert.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = if (restartable.size > 1 && alert.label.isNotBlank()) {
                            stringResource(R.string.notif_timer_restart_labeled, alert.label)
                        } else {
                            stringResource(R.string.timer_restart)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
