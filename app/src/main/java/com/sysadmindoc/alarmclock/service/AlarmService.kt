package com.sysadmindoc.alarmclock.service

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.*
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import android.util.Log
import android.view.Display
import androidx.annotation.OptIn as AndroidXOptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.core.app.NotificationCompat
import com.sysadmindoc.alarmclock.data.local.entity.AlarmIncidentEvent
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.preferences.ChallengeAudioDuckLimits
import com.sysadmindoc.alarmclock.receiver.WakeConfirmReceiver
import com.sysadmindoc.alarmclock.data.remote.WeatherCodes
import com.sysadmindoc.alarmclock.data.repository.AlarmEventRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmIncidentRepository
import com.sysadmindoc.alarmclock.data.repository.AlarmRepository
import com.sysadmindoc.alarmclock.data.repository.CalendarRepository
import com.sysadmindoc.alarmclock.data.repository.WeatherRepository
import com.sysadmindoc.alarmclock.directboot.DirectBootAlarmCache
import com.sysadmindoc.alarmclock.domain.OnCallDndOverride
import com.sysadmindoc.alarmclock.domain.OneOffRing
import com.sysadmindoc.alarmclock.domain.AlarmScheduler
import com.sysadmindoc.alarmclock.domain.SnoozeCapOutcome
import com.sysadmindoc.alarmclock.domain.SnoozeCapPolicy
import com.sysadmindoc.alarmclock.domain.SnoozeCutoff
import com.sysadmindoc.alarmclock.domain.SnoozeLength
import com.sysadmindoc.alarmclock.domain.SpotifyUriNormalizer
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantClient
import com.sysadmindoc.alarmclock.receiver.DismissReceiver
import com.sysadmindoc.alarmclock.receiver.SnoozeCountdownReceiver
import com.sysadmindoc.alarmclock.receiver.SnoozeReceiver
import com.sysadmindoc.alarmclock.ui.alarmfiring.MorningBriefingActivity
import com.sysadmindoc.alarmclock.util.AlarmTimeFormatter
import com.sysadmindoc.alarmclock.util.AlarmPublicText
import com.sysadmindoc.alarmclock.wear.WearNextAlarmBridge
import com.sysadmindoc.alarmclock.worker.GuardianCountdown
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

/**
 * Foreground service that handles alarm firing:
 * - Plays alarm sound with gradual volume increase
 * - Triggers vibration
 * - Shows full-screen notification + launches dismiss/snooze Activity
 * - Handles snooze and dismiss actions
 */
@AndroidEntryPoint
class AlarmService : Service() {

    @Inject lateinit var repository: AlarmRepository
    @Inject lateinit var alarmScheduler: AlarmScheduler
    @Inject lateinit var eventRepository: AlarmEventRepository
    @Inject lateinit var alarmIncidentRepository: AlarmIncidentRepository
    @Inject lateinit var preferencesManager: com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
    @Inject lateinit var webhookService: WebhookService
    @Inject lateinit var homeAssistantClient: HomeAssistantClient
    @Inject lateinit var alarmEventBroadcaster: AlarmEventBroadcaster
    @Inject lateinit var wearNextAlarmBridge: WearNextAlarmBridge
    @Inject lateinit var dismissActionExecutor: DismissActionExecutor
    @Inject lateinit var weatherRepository: WeatherRepository
    @Inject lateinit var calendarRepository: CalendarRepository

    companion object {
        const val ACTION_START_ALARM = "com.sysadmindoc.alarmclock.START_ALARM"
        const val ACTION_SNOOZE = "com.sysadmindoc.alarmclock.SNOOZE"
        const val ACTION_DISMISS = "com.sysadmindoc.alarmclock.DISMISS"
        const val ACTION_SET_CHALLENGE_DUCKING =
            "com.sysadmindoc.alarmclock.SET_CHALLENGE_DUCKING"
        const val ACTION_END_TEST = "com.sysadmindoc.alarmclock.END_ALARM_TEST"
        const val EXTRA_CUSTOM_SNOOZE_MINUTES = "custom_snooze_minutes"
        const val EXTRA_SNOOZE_UNTIL_MILLIS = "snooze_until_millis"
        const val EXTRA_CHALLENGE_RETRY_COUNT = "challenge_retry_count"
        const val EXTRA_CHALLENGE_SOLVE_TIME_MS = "challenge_solve_time_ms"
        const val EXTRA_WAKE_CONFIRM_REFIRE_COUNT = "wake_confirm_refire_count"

        /** When a ring brought back after a restart first began. */
        const val EXTRA_RING_STARTED_AT = "ring_started_at"
        const val EXTRA_CHALLENGE_DUCKING_ACTIVE = "challenge_ducking_active"
        const val EXTRA_CHALLENGE_DUCK_PERCENT = "challenge_duck_percent"
        private const val MIN_CUSTOM_SNOOZE_MINUTES = 1
        private const val MAX_CUSTOM_SNOOZE_MINUTES = SnoozeLength.MAX_MINUTES

        const val CHANNEL_ALARM = "alarm_channel"
        const val CHANNEL_UPCOMING = "upcoming_alarm_channel"
        const val CHANNEL_MISSED = "missed_alarm_channel"
        // v1.12.1 (roadmap N8): dedicated channel for "your timer finished"
        // posts so the user can disable just timer pings without losing the
        // missed-alarm reliability path.
        const val CHANNEL_TIMER = "timer_finished_channel"
        const val NOTIFICATION_ID = 1001
        const val MISSED_NOTIFICATION_ID = 1003
        const val DEFAULT_AUTO_SILENCE_MINUTES = 10L
        private const val WAKE_LOCK_MILLIS = 30 * 60 * 1000L
        // Grace period for a Media3 player to actually start before we assume it
        // stalled and fall back to the default tone. The Spotify watchdog shares
        // it, and its bringFiringScreenBack launch is only allowed because it lands
        // inside Android's ~10 s background-start grace period after the ringing
        // screen was last visible (BAL_ALLOW_GRACE_PERIOD). Keep this under 10 s.
        internal const val PLAYBACK_START_TIMEOUT_MS = 8_000L
        private const val TAG = "AlarmService"

        /**
         * Ringing notifications posted by a foreground service (this one, the
         * timer and the direct-boot ring) are colorized. Android 16 (first
         * release) auto-groups an app's notifications once it has several and
         * marks each grouped one silent, and SystemUI never launches a silent
         * notification's full-screen intent. A colorized foreground-service
         * notification is exempt from that grouping (GroupHelper
         * isNotificationGroupable), so the ringing screen still opens on its
         * own. Colour can't exempt a post that isn't a foreground service's.
         */
        internal const val ALARM_NOTIFICATION_COLOR = 0xFF1F5FA0.toInt()

        /**
         * The service's first post for a ring. SystemUI decides on a
         * full-screen launch only when a notification is added, never when
         * it's updated, so this one has to carry the ringing screen unless
         * the app is open ([setRingingScreen]). The labelled notification
         * that replaces it later can't launch it.
         */
        internal fun placeholderNotification(
            context: Context,
            firing: PendingIntent,
            appOpen: Boolean
        ): Notification =
            NotificationCompat.Builder(context, CHANNEL_ALARM)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle(context.getString(R.string.notif_alarm_title))
                .setContentText(context.getString(R.string.notif_alarm_ringing))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setColor(ALARM_NOTIFICATION_COLOR)
                .setColorized(true)
                .setRingingScreen(firing, appOpen)
                .setOngoing(true)
                .setAutoCancel(false)
                .build()

        /**
         * Points a ringing post at the ringing screen. SystemUI keeps a
         * heads-up card that has a full-screen intent up until it's swiped
         * away (HeadsUpManagerImpl isSticky), and with the app open that card
         * sat over the ringing screen and hid its top. The service opens the
         * screen itself then, so the post goes without one and its card
         * times out.
         */
        internal fun NotificationCompat.Builder.setRingingScreen(
            firing: PendingIntent,
            appOpen: Boolean
        ): NotificationCompat.Builder = apply {
            setContentIntent(firing)
            if (!appOpen) setFullScreenIntent(firing, true)
        }

        /**
         * Phone calls only: ringing, screening or in progress. Not
         * MODE_IN_COMMUNICATION, which VoIP and voice-chat apps hold for as
         * long as a session lasts, so someone asleep on a voice call would
         * otherwise wake to a muted alarm.
         */
        internal fun isCallAudioMode(mode: Int): Boolean =
            mode == AudioManager.MODE_RINGTONE ||
                mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_CALL_SCREENING

        /** Whether one of the app's screens is in the foreground right now. */
        internal fun appOnScreen(): Boolean =
            ActivityManager.RunningAppProcessInfo()
                .also { ActivityManager.getMyMemoryState(it) }
                .importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

        data class ActiveAlarmSnapshot(
            val alarmId: Long,
            val scheduledAt: Long,
            val fireId: String,
            val isTestRun: Boolean = false
        )

        /**
         * v1.5.1: Live-alarm state surfaced to [MissedAlarmUnlockReceiver] and
         * [MainActivity] so they can detect a firing alarm. AtomicReference
         * ensures readers always see a consistent triplet — the previous three
         * separate @Volatile fields could tear across concurrent reads.
         */
        @JvmField
        internal val activeAlarm = AtomicReference<ActiveAlarmSnapshot?>(null)

        internal val activeAlarmId: Long get() = activeAlarm.get()?.alarmId ?: -1L

        /**
         * The ringing screen calls this as it closes on a snooze or dismiss. The
         * service clears the snapshot too, but only after a database read, and
         * MainActivity resuming in that gap opened the ringing screen again.
         * Matching [fireId] keeps a stale screen from releasing a newer alarm.
         */
        internal fun releaseActiveAlarm(fireId: String) {
            val current = activeAlarm.get() ?: return
            if (current.fireId == fireId) activeAlarm.compareAndSet(current, null)
        }

        fun createNotificationChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)

            val alarmChannel = NotificationChannel(
                CHANNEL_ALARM,
                context.getString(R.string.alarm_notification_channel),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_alarm_desc)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(alarmChannel)

            // For a ring whose service Android refused to start. The tone ships
            // in the app, so it doesn't hang on the phone's default sound.
            val backupToneChannel = NotificationChannel(
                AlarmFullScreenFallback.CHANNEL_TONE,
                context.getString(R.string.backup_tone_notification_channel),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notif_channel_backup_tone_desc)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(
                    AlarmToneFallback.bundledToneByName(context.packageName),
                    AlarmAudioRouting.alarmSonificationAttributes()
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 400, 600, 400)
            }
            nm.createNotificationChannel(backupToneChannel)

            val upcomingChannel = NotificationChannel(
                CHANNEL_UPCOMING,
                context.getString(R.string.upcoming_notification_channel),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notif_channel_upcoming_desc)
            }
            nm.createNotificationChannel(upcomingChannel)

            val missedChannel = NotificationChannel(
                CHANNEL_MISSED,
                context.getString(R.string.missed_notification_channel),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_missed_desc)
            }

            // v1.12.1 (roadmap N8): timer-finished channel. IMPORTANCE_HIGH
            // so it heads-up and bypasses standard "minimised" treatment,
            // mirroring the missed-alarm class. Vibration is disabled at the
            // channel — the timer's own MediaPlayer + vibrator handle the
            // foreground experience; this notification is the
            // user-isn't-looking-at-the-app surface.
            val timerChannel = NotificationChannel(
                CHANNEL_TIMER,
                context.getString(R.string.notif_channel_timer_finished),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_timer_finished_desc)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(timerChannel)
            nm.createNotificationChannel(missedChannel)
        }
    }

    private var alarmPlayback: AlarmPlaybackPlayer? = null
    private var mediaSession: MediaSession? = null
    private var vibrator: Vibrator? = null
    // The gradual fade-in. Read from the escalation's coroutine on IO.
    @Volatile
    private var volumeJob: Job? = null
    private var hapticOnlyJob: Job? = null
    // Fires the guaranteed default tone if the Media3 player never actually
    // starts (stuck buffering with no onPlayerError) so the alarm can't ring silently.
    private var playbackWatchdogJob: Job? = null
    private var spotifyLaunchJob: Job? = null
    // Looks, shortly after the ringing screen was launched with the app open
    // or relaunched by the Spotify fallback, whether it really showed.
    // Separate from the watchdog, which the fallback cancels.
    private var firingScreenCheckJob: Job? = null
    // The fire whose ringing screen Android kept behind another app. Its
    // notification says so and tapping it opens the screen.
    private var screenBlockedFireId: String? = null
    // The latest ringing post went without a full-screen intent because the
    // app was on screen ([appOpenForRingingPost]).
    @Volatile
    private var postedWithoutFullScreen = false
    // Spotify was opened over the ringing screen while the app was open, and
    // the post went out again with the full-screen intent so its card stays
    // up over Spotify with Snooze and Dismiss on it.
    @Volatile
    private var spotifyForcedFullScreen = false
    @Volatile
    private var forceBuiltInSpeakerForFallback: Boolean = false
    private var currentAlarmId: Long = -1
    // Written on the main thread, read by the ringing checks on IO.
    @Volatile
    private var currentFireId: String = ""
    private var currentScheduledAt: Long = 0L
    private var alarmFiredAt: Long = 0
    private var autoSilenceJob: Job? = null
    private var backupSoundJob: Job? = null
    private var volumeLockJob: Job? = null
    private val nameSpeaker = RingNameSpeaker(
        this,
        // As loud as the ring would be without it, through a fade-in or a turned-down challenge.
        voiceVolume = { ringGain(onCall = false) },
        onToneChange = { applyPlaybackGain() }
    )
    // Every STREAM_ALARM write of a ring goes through here (#74).
    private val streamVolume: AlarmStreamVolume? by lazy {
        (getSystemService(AUDIO_SERVICE) as? AudioManager)?.let(::AlarmStreamVolume)
    }
    private val audioFocus: AlarmAudioFocus? by lazy {
        (getSystemService(AUDIO_SERVICE) as? AudioManager)?.let(::AlarmAudioFocus)
    }
    private var flashlightJob: Job? = null
    private var snoozeCutoffJob: Job? = null
    // Plays the sound once the alarm's own sound delay is over.
    private var soundDelayJob: Job? = null
    private var currentSnoozeCount: Int = 0
    private var currentWakeConfirmRefireCount: Int = 0
    // True while the ring in progress is a "Test now" run. Set together with
    // currentAlarmId; every path that leaves something behind reads it.
    @Volatile
    private var currentIsTest: Boolean = false
    private val outcomes by lazy {
        AlarmOutcomeEffects(
            eventRepository = eventRepository,
            incidentRepository = alarmIncidentRepository,
            webhookService = webhookService,
            dismissActionExecutor = dismissActionExecutor,
            alarmScheduler = alarmScheduler,
            wearBridge = wearNextAlarmBridge,
            homeAssistantClient = if (::homeAssistantClient.isInitialized) homeAssistantClient else null,
            eventBroadcaster = if (::alarmEventBroadcaster.isInitialized) alarmEventBroadcaster else null
        )
    }
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val duckingOnlyStart = DuckingOnlyStart { stopSelfResult(it) }
    private var wakeLock: PowerManager.WakeLock? = null
    // v1.9.1: AtomicBoolean (was @Volatile Boolean). Multiple coroutines on
    // serviceScope's IO dispatcher can race the foreground stop path — e.g.
    // the auto-silence job firing at the same moment the user taps Dismiss.
    // The previous check-then-act on a volatile Boolean was non-atomic, so
    // both paths could pass the `if (isForeground)` guard and call
    // stopForeground() twice; some OEMs (Samsung One UI 6) treat the second
    // call as fatal. compareAndSet makes the transition single-fire.
    private val isForeground = AtomicBoolean(false)
    // The alarm ringing without a foreground service behind its notification.
    private val unprotectedAlarm = AtomicReference<Alarm?>(null)
    // The alarm the ringing notification is about, for putting it back after a swipe.
    @Volatile
    private var notifiedAlarm: Alarm? = null
    private val swipeWatcher = RingSwipeWatcher(this, NOTIFICATION_ID) { putNotificationBack() }
    private val coverDisplay = CoverDisplayLauncher(this)
    // v1.5.1: Guard against re-entering startAudio() from the internet-radio
    // error path — if both the radio and the default fallback fail, we could
    // otherwise leak orphaned playback instances.
    private val audioStarting = AtomicBoolean(false)

    // v1.11.2 (roadmap N2): Telephony-aware muting. When a call is OFFHOOK or
    // RINGING during alarm playback the player drops to PHONE_CALL_GAIN,
    // quiet enough to talk over and still enough to wake someone who dozed
    // off on the phone. On IDLE the player is
    // restored to full volume. We register on first startAudio() and
    // unregister in stopAlarmPlayback()/onDestroy() so the listener only
    // exists while the alarm is actually ringing — registering globally
    // would mean every passive call state change touched the player ref.
    @Volatile
    private var phoneCallActive: Boolean = false
    @Volatile
    private var challengeAudioDuckingActive: Boolean = false
    @Volatile
    private var challengeAudioDuckPercent: Int = 35
    @Volatile
    private var playbackRampGain: Float = 1f
    private var audioModeChangedListener: AudioManager.OnModeChangedListener? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        OnCallDndOverride.restoreStale(this)
        createNotificationChannels(this)

        // v1.5.4: Safe cast + defensive try around acquire(); rare OEM builds
        // throw SecurityException from newWakeLock() when the process is in a
        // restricted state.
        //
        // v1.11.4 (roadmap N4) Play wake-lock policy audit:
        //   This wake lock is held by AlarmService — a `mediaPlayback`
        //   foreground service playing AudioAttributes.USAGE_ALARM content.
        //   Both the FGS type and the alarm-audio activity are documented
        //   exempt categories under the Play Store March-2026 wake-lock
        //   technical-quality treatment, so the 30-minute ceiling does not
        //   count against the 2 h / 24 h non-exempt budget. The wake lock
        //   is released in onDestroy() as soon as the alarm is dismissed,
        //   snoozed, or auto-silenced — in practice the held time is the
        //   few seconds between alarm-fire and user-dismiss.
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        try {
            wakeLock = pm?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "AlarmClockXtreme::AlarmWakeLock"
            )?.apply {
                // A ring that holds its sound back takes the lock again for longer.
                setReferenceCounted(false)
                acquire(WAKE_LOCK_MILLIS) // covers max auto-silence; released in onDestroy()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Wake lock acquisition failed", e)
        }
        com.sysadmindoc.alarmclock.receiver.AlarmDeliveryWakeLock.releaseActive()
    }

    private fun stickyIfRealAlarmRinging(): Int =
        if (currentAlarmId != -1L && !currentIsTest) START_STICKY else START_NOT_STICKY

    private fun beginAlarmRing(
        alarmId: Long,
        scheduledAt: Long,
        fireId: String,
        testRun: Boolean,
        wakeConfirmRefireCount: Int,
        redelivered: Boolean,
        startedAtMillis: Long = System.currentTimeMillis(),
        startedElapsedMillis: Long = android.os.SystemClock.elapsedRealtime()
    ): Int {
        // Cancel any prior auto-silence/fade jobs before starting new alarm
        autoSilenceJob?.cancel()
        volumeJob?.cancel()
        stopAlarmPlayback()
        AlarmFullScreenFallback.stopTone(this)
        currentAlarmId = alarmId
        currentScheduledAt = scheduledAt
        currentFireId = fireId
        currentIsTest = testRun
        spotifyForcedFullScreen = false
        FiringScreenPresence.ringStarted(fireId)
        activeAlarm.set(ActiveAlarmSnapshot(alarmId, scheduledAt, fireId, testRun))
        if (!testRun) {
            AlarmRuntimeState.setActiveRing(
                context = this,
                alarmId = alarmId,
                scheduledAt = scheduledAt,
                fireId = fireId,
                wakeConfirmRefireCount = wakeConfirmRefireCount,
                startedAtMillis = startedAtMillis,
                startedElapsedMillis = startedElapsedMillis
            )
        }
        currentSnoozeCount = readPersistedSnoozeCount(alarmId, testRun)
        currentWakeConfirmRefireCount = wakeConfirmRefireCount
        alarmFiredAt = System.currentTimeMillis()
        recordIncidentAsync(
            type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
            status = AlarmIncidentEvent.STATUS_RECEIVED,
            reasonCode = if (redelivered) {
                AlarmIncidentEvent.REASON_START_COMMAND_REDELIVERED
            } else {
                AlarmIncidentEvent.REASON_START_COMMAND_RECEIVED
            },
            source = "AlarmService"
        )
        activateAlarmMediaSession(if (redelivered) "START_COMMAND_STICKY_RESTORE" else "START_COMMAND")
        // v1.5.4: Android 14+ requires startForeground() within ~5 s of
        // startForegroundService() or the app crashes with
        // ForegroundServiceDidNotStartInTimeException. Previously the
        // call happened inside the IO-dispatched coroutine below, which
        // on a busy device (cold start from Doze, heavy IO contention)
        // could miss the window. Promote startForeground() out of the
        // coroutine using a placeholder; startAlarm() later replaces
        // the notification via nm.notify() with the labelled version.
        startForegroundWithPlaceholder()
        serviceScope.launch { startAlarm(alarmId, testRun, fireId) }
        return if (!testRun) START_STICKY else START_NOT_STICKY
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            val persisted = AlarmRuntimeState.readActiveRing(this)
            if (persisted == null) {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            val restoredFireId = persisted.fireId.ifBlank {
                AlarmIncidentEvent.fireIdFor(persisted.alarmId, persisted.scheduledAt)
            }
            return beginAlarmRing(
                alarmId = persisted.alarmId,
                scheduledAt = persisted.scheduledAt,
                fireId = restoredFireId,
                testRun = false,
                wakeConfirmRefireCount = persisted.wakeConfirmRefireCount,
                redelivered = true,
                startedAtMillis = persisted.startedAtMillis,
                startedElapsedMillis = persisted.startedElapsedMillis
            )
        }
        duckingOnlyStart.onCommand(intent.action == ACTION_SET_CHALLENGE_DUCKING)
        when (intent.action) {
            ACTION_START_ALARM -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                if (alarmId != -1L) {
                    val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
                    val fireId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID)
                        ?: AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt)
                    val testRun = AlarmTestRun.isTestRun(intent)
                    // A test never talks over a real alarm that is ringing.
                    if (testRun && currentAlarmId != -1L && !currentIsTest) {
                        return START_STICKY
                    }
                    // A real alarm takes over from any test, and a test's
                    // snooze or wake check must not ring on top of it later.
                    if (!testRun) AlarmTestRun.cancelPending(this)
                    // A different alarm still mid-ring is being preempted (two
                    // alarms in the same minute, or one firing inside another's
                    // auto-silence window). Finalize it first: record the missed
                    // outcome and re-arm its next occurrence — otherwise a
                    // repeating alarm is left with a stale past nextTriggerTime
                    // and no armed PendingIntent, silently losing every future
                    // occurrence until the next full reschedule pass. A test
                    // being cut short has nothing to finalize.
                    val preemptedAlarmId = currentAlarmId
                    val shouldFinalizePreempted =
                        preemptedAlarmId != -1L && preemptedAlarmId != alarmId && !currentIsTest
                    val preemptedScheduledAt = currentScheduledAt
                    val preemptedFiredAt = alarmFiredAt
                    val preemptedSnoozeCount = currentSnoozeCount
                    val preemptedFireId = currentFireId
                    val preemptedRefire = currentWakeConfirmRefireCount > 0
                    val startMode = beginAlarmRing(
                        alarmId = alarmId,
                        scheduledAt = scheduledAt,
                        fireId = fireId,
                        testRun = testRun,
                        wakeConfirmRefireCount = intent.getIntExtra(
                            EXTRA_WAKE_CONFIRM_REFIRE_COUNT, 0
                        ),
                        redelivered = flags and START_FLAG_REDELIVERY != 0,
                        startedAtMillis = intent.getLongExtra(EXTRA_RING_STARTED_AT, 0L)
                            .takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                    // Launch preemption finalization AFTER beginAlarmRing commits
                    // the new active ring id so finalizing the old alarm on IO
                    // cannot race ahead and clear the new ring.
                    if (shouldFinalizePreempted) {
                        // Has to finish even when the new alarm is dismissed at
                        // once and takes this service down with it.
                        val contactPassedOn = serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            withContext(NonCancellable + Dispatchers.IO) {
                                handOverGuardian(preemptedAlarmId, alarmId.takeUnless { testRun })
                            }
                        }
                        serviceScope.launch {
                            contactPassedOn.join()
                            finalizePreemptedAlarm(
                                alarmId = preemptedAlarmId,
                                scheduledAt = preemptedScheduledAt,
                                firedAt = preemptedFiredAt,
                                snoozeCount = preemptedSnoozeCount,
                                fireId = preemptedFireId,
                                wakeCheckRefire = preemptedRefire
                            )
                        }
                    }
                    return startMode
                }
            }
            ACTION_SNOOZE -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, currentAlarmId)
                val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, currentScheduledAt)
                val fireId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID)
                    ?: currentFireId.ifBlank { AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt) }
                val customMinutes = intent.getIntExtra(EXTRA_CUSTOM_SNOOZE_MINUTES, -1)
                    .takeIf { it > 0 }
                    ?.coerceIn(MIN_CUSTOM_SNOOZE_MINUTES, MAX_CUSTOM_SNOOZE_MINUTES)
                val snoozeAtMillis = intent.getLongExtra(EXTRA_SNOOZE_UNTIL_MILLIS, -1L)
                    .takeIf { it > System.currentTimeMillis() }
                val testRun = AlarmTestRun.isTestRun(intent)
                when (RingActionRouting.target(currentAlarmId, currentIsTest, alarmId, testRun)) {
                    // A leftover test action never snoozes a real alarm.
                    RingActionRouting.Target.REFUSED -> return stickyIfRealAlarmRinging()
                    // Another alarm's snooze (its fallback screen or card, from
                    // before this ring took over) snoozes that alarm only.
                    RingActionRouting.Target.OTHER_ALARM -> {
                        serviceScope.launch {
                            snoozeOtherAlarm(alarmId, scheduledAt, fireId, customMinutes, snoozeAtMillis)
                        }
                        return stickyIfRealAlarmRinging()
                    }
                    RingActionRouting.Target.RINGING -> Unit
                }
                // v1.5.1: If the service was killed+restarted between fire and
                // snooze, currentSnoozeCount is 0 (fresh instance). Re-read the
                // persisted count so the progressive-snooze ladder doesn't reset.
                if (currentAlarmId == -1L && alarmId > 0L) {
                    currentAlarmId = alarmId
                    currentScheduledAt = scheduledAt
                    currentFireId = fireId
                    currentIsTest = testRun
                    currentSnoozeCount = readPersistedSnoozeCount(alarmId, testRun)
                    alarmFiredAt = RingActionRouting.firedAtForAction(
                        scheduledAt = scheduledAt,
                        nowMillis = System.currentTimeMillis(),
                        earlyDismiss = false,
                        challengeSolveTimeMs = 0L
                    )
                }
                val runIsTest = if (currentAlarmId != -1L) currentIsTest else testRun
                serviceScope.launch { snoozeAlarm(alarmId, customMinutes, snoozeAtMillis, runIsTest) }
                return stickyIfRealAlarmRinging()
            }
            ACTION_SET_CHALLENGE_DUCKING -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                if (alarmId == currentAlarmId && alarmId > 0L) {
                    challengeAudioDuckingActive = intent.getBooleanExtra(
                        EXTRA_CHALLENGE_DUCKING_ACTIVE,
                        false
                    )
                    challengeAudioDuckPercent = intent.getIntExtra(
                        EXTRA_CHALLENGE_DUCK_PERCENT,
                        35
                    ).coerceIn(
                        ChallengeAudioDuckLimits.MIN_PERCENT,
                        ChallengeAudioDuckLimits.MAX_PERCENT
                    )
                    applyPlaybackGain()
                } else {
                    duckingOnlyStart.stopIfOrphaned(startId)
                }
                return stickyIfRealAlarmRinging()
            }
            ACTION_END_TEST -> {
                if (currentAlarmId != -1L && currentIsTest) {
                    endTestRun()
                    return START_NOT_STICKY
                }
                return stickyIfRealAlarmRinging()
            }
            ACTION_DISMISS -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, currentAlarmId)
                val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, currentScheduledAt)
                val fireId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID)
                    ?: currentFireId.ifBlank { AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt) }
                val challengeRetryCount = intent
                    .getIntExtra(EXTRA_CHALLENGE_RETRY_COUNT, 0)
                    .coerceAtLeast(0)
                val challengeSolveTimeMs = intent
                    .getLongExtra(EXTRA_CHALLENGE_SOLVE_TIME_MS, 0L)
                    .coerceAtLeast(0L)
                val testRun = AlarmTestRun.isTestRun(intent)
                val earlyDismiss = AlarmFireDismissContract.isEarlyDismiss(intent)
                when (RingActionRouting.target(currentAlarmId, currentIsTest, alarmId, testRun, earlyDismiss)) {
                    // A leftover test action never dismisses a real alarm, and
                    // a snoozed alarm ended early (#84) never ends a test of it.
                    RingActionRouting.Target.REFUSED -> {
                        if (earlyDismiss) {
                            recordIncidentAsync(
                                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                                status = AlarmIncidentEvent.STATUS_SKIPPED,
                                reasonCode = "EARLY_DISMISS_REFUSED_OTHER_RING",
                                source = "AlarmService",
                                alarmId = alarmId,
                                fireId = fireId,
                                scheduledAt = scheduledAt,
                                testRun = false
                            )
                        }
                        return stickyIfRealAlarmRinging()
                    }
                    // Another alarm's dismiss ends that alarm's own occurrence
                    // and leaves this ring alone.
                    RingActionRouting.Target.OTHER_ALARM -> {
                        serviceScope.launch {
                            dismissOtherAlarm(
                                alarmId = alarmId,
                                scheduledAt = scheduledAt,
                                fireId = fireId,
                                challengeRetryCount = challengeRetryCount,
                                challengeSolveTimeMs = challengeSolveTimeMs,
                                earlyDismiss = earlyDismiss
                            )
                        }
                        return stickyIfRealAlarmRinging()
                    }
                    RingActionRouting.Target.RINGING -> Unit
                }
                // v1.5.1: Same service-restart protection as ACTION_SNOOZE.
                if (currentAlarmId == -1L && alarmId > 0L) {
                    currentAlarmId = alarmId
                    currentScheduledAt = scheduledAt
                    currentFireId = fireId
                    currentIsTest = testRun
                    currentSnoozeCount = readPersistedSnoozeCount(alarmId, testRun)
                    // The history counts a response time and a streak day only
                    // for a row that says when its ring started.
                    alarmFiredAt = RingActionRouting.firedAtForAction(
                        scheduledAt = scheduledAt,
                        nowMillis = System.currentTimeMillis(),
                        earlyDismiss = earlyDismiss,
                        challengeSolveTimeMs = challengeSolveTimeMs
                    )
                }
                val runIsTest = if (currentAlarmId != -1L) currentIsTest else testRun
                if (!runIsTest) AlarmRuntimeState.clearActiveRing(this, expectedAlarmId = alarmId)
                serviceScope.launch {
                    dismissAlarm(
                        alarmId = alarmId,
                        challengeRetryCount = challengeRetryCount,
                        challengeSolveTimeMs = challengeSolveTimeMs,
                        testRun = runIsTest
                    )
                }
                return START_NOT_STICKY
            }
        }
        return stickyIfRealAlarmRinging()
    }

    private suspend fun startAlarm(alarmId: Long, testRun: Boolean, fireId: String) {
        // The countdown belongs to a real snooze, which a test leaves running.
        if (!testRun) SnoozeCountdownReceiver.cancel(this)
        // v1.5.1: Sanitise before any downstream logic touches the row. This
        // catches corrupt challengeType / vibrationPattern / specificDate /
        // ringtonePool entries so a bad backup restore or buggy older-version
        // write can't crash the firing path.
        val alarm = repository.getById(alarmId)?.sanitized() ?: run {
            if (currentFireId != fireId) return
            recordIncident(
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "ALARM_ROW_MISSING",
                source = "AlarmService",
                testRun = testRun
            )
            clearAlarmRuntimeState(alarmId, testRun)
            activeAlarm.set(null)
            releaseAlarmMediaSession()
            stopSelf()
            return
        }
        if (currentFireId != fireId) return

        val settings = preferencesManager.getCurrentSettings()
        if (currentFireId != fireId) return
        OnCallDndOverride.begin(this, settings.onCallModeEnabled)

        // v1.5.4: startForeground() was already called synchronously in
        // onStartCommand with a placeholder to satisfy Android 14+ timing.
        // Update the notification in-place with the fully-labelled version.
        val notification = buildAlarmNotification(alarm)
        if (currentFireId != fireId) return
        outcomes.publishFiring(testRun, alarm)
        if (!testRun) {
            AlarmRuntimeState.readActiveRing(this)?.takeIf { it.alarmId == alarmId }?.let {
                DirectBootAlarmCache.saveRinging(
                    this, alarm, it.scheduledAt, it.startedAtMillis,
                    is24Hour = preferencesManager.getCachedSettings().is24HourFormat
                )
            }
        }
        try {
            if (isForeground.compareAndSet(false, true)) {
                try {
                    RingForeground.start(this, NOTIFICATION_ID, notification)
                    unprotectedAlarm.set(null)
                } catch (e: Exception) {
                    // The ring plays on either way, and without this nobody
                    // could see it or stop it.
                    isForeground.set(false)
                    unprotectedAlarm.set(alarm)
                    RingForeground.postAlone(this, NOTIFICATION_ID, notification)
                    recordIncident(
                        type = AlarmIncidentEvent.TYPE_FOREGROUND_PROMOTION,
                        status = AlarmIncidentEvent.STATUS_FAILED,
                        reasonCode = "ALARM_POSTED_WITHOUT_FOREGROUND_${e.javaClass.simpleName}",
                        source = "AlarmService"
                    )
                }
            } else {
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification)
            }
            recordIncident(
                type = AlarmIncidentEvent.TYPE_NOTIFICATION,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "ALARM_NOTIFICATION_POSTED",
                source = "AlarmService"
            )
        } catch (e: Exception) {
            // Service may already be foregrounded or the system may reject
            // an update during teardown; neither is fatal — the alarm still
            // plays and the firing Activity is launched below.
            recordIncident(
                type = AlarmIncidentEvent.TYPE_NOTIFICATION,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "ALARM_NOTIFICATION_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
        }

        if (currentFireId != fireId) return
        val firingIntent = AlarmFireDismissContract.firingActivityIntent(
            context = this,
            alarmId = alarmId,
            scheduledAt = currentScheduledAt,
            fireId = fireId,
            testRun = testRun
        )
        try {
            startActivity(firingIntent)
            // Requested, not succeeded: Android refuses a background launch
            // without throwing. FIRING_ACTIVITY_CREATED, logged by the screen
            // itself, is the proof that it opened.
            recordIncident(
                type = AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "FIRING_ACTIVITY_LAUNCHED",
                source = "AlarmService"
            )
        } catch (e: Exception) {
            recordIncident(
                type = AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "FIRING_ACTIVITY_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
        }
        coverDisplay.start(firingIntent, ::recordDisplayMove)
        // Without a full-screen intent on the post, nothing else puts the
        // screen up if the app left the screen before this launch and Android
        // refused it. A newer ring that took over in the meantime runs its own,
        // even one for the same alarm (a real ring replacing a test).
        if (postedWithoutFullScreen && currentFireId == fireId) {
            confirmFiringScreenShown(alarm, fireId, afterSpotify = false)
        }
        // A newer ring that took over while this one was starting owns the
        // sound, vibration and follow-ups from here on. Its start command
        // already put this ring on record as preempted.
        if (currentFireId != fireId) return

        val flashingAllowed = com.sysadmindoc.alarmclock.util.MotionPolicy.allowsMotion(
            this,
            settings.reduceMotionAndFlashing
        )
        val strobe = AlarmFlashlightController.strobePlan(alarm, flashingAllowed)
        // An alarm that vibrates or flashes first and plays its sound later.
        // Both start now, whatever the vibration's own delay says: until the
        // sound comes they are all this alarm has. With neither, it doesn't wait.
        var soundDelayMillis = AlarmSoundDelay.millisLeft(
            alarm = alarm,
            ringStartedAt = AlarmRuntimeState.readActiveRing(this)
                ?.takeIf { !testRun && it.alarmId == alarmId }
                ?.startedAtMillis
                ?: alarmFiredAt,
            nowMillis = System.currentTimeMillis(),
            wakeCheckRing = currentWakeConfirmRefireCount > 0
        )
        var vibratingFirst = false
        if (soundDelayMillis > 0L) {
            vibratingFirst = alarm.vibrationEnabled &&
                AlarmSoundDelay.vibrationAllowed(this) &&
                startVibration(alarm)
            strobe?.let(::startFlashlightStrobe)
            if (!vibratingFirst && flashlightJob == null) soundDelayMillis = 0L
        }
        if (soundDelayMillis > 0L) {
            holdSound(alarm, fireId, soundDelayMillis, onlySignal = flashlightJob.takeUnless { vibratingFirst })
        } else {
            // Remember where STREAM_ALARM sat before this ring touches it (#74).
            streamVolume?.beginRing()
            startAudio(alarm, fireId)
        }

        AlarmHapticController.vibrationDelayMillis(alarm)?.takeUnless { vibratingFirst }?.let { delayMillis ->
            // v1.12.0 (roadmap N7): optional pre-vibration delay. Defers haptic
            // onset for `vibrationDelaySeconds` so it can pair with a long
            // gradualVolumeSeconds fade-in ("audio first, vibration when the
            // fade is well underway"). The delay job is cancellable via
            // volumeJob's parent scope — snooze / dismiss / auto-silence all
            // cancel serviceScope, so a queued vibration never fires after the
            // alarm is gone.
            if (delayMillis > 0) {
                serviceScope.launch {
                    kotlinx.coroutines.delay(delayMillis)
                    // Re-check the live ring: service-restart races could
                    // otherwise vibrate for an alarm the user already
                    // dismissed, or for a ring a newer one took over.
                    if (currentFireId == fireId) startVibration(alarm)
                }
            } else {
                startVibration(alarm)
            }
        }

        // F8: Webhook on alarm fire (fire-and-forget on its own scope; see WebhookService)
        if (currentFireId != fireId) return
        outcomes.fireWebhook(
            testRun = testRun,
            event = WebhookEvent.AlarmFired,
            alarm = alarm,
            timeFormatted = wireAlarmTime(alarm),
            scheduledForMillis = currentScheduledAt.takeIf { it > 0L },
            fireId = fireId
        )

        // Auto-silence after timeout - records as missed. A test that times
        // out just goes quiet: it was never a missed alarm.
        val autoSilenceMinutes = settings.autoSilenceMinutes.toLong()
        if (autoSilenceMinutes > 0) {
            autoSilenceJob = serviceScope.launch {
                // Counted from the sound, or a long sound delay would end in silence.
                kotlinx.coroutines.delay(soundDelayMillis + autoSilenceMinutes * 60 * 1000L)
                if (currentFireId != fireId) return@launch
                val missedAlarm = repository.getById(alarmId)?.sanitized()
                val autoSnoozeEnabled = runCatching {
                    preferencesManager.getCurrentSettings().autoSnoozeOnTimeout
                }.getOrDefault(settings.autoSnoozeOnTimeout)
                if (missedAlarm != null &&
                    !testRun &&
                    SnoozeCapPolicy.shouldAutoSnoozeOnTimeout(
                        alarm = missedAlarm,
                        snoozeCount = currentSnoozeCount,
                        autoSnoozeOnTimeoutEnabled = autoSnoozeEnabled,
                        unansweredRounds = AlarmRuntimeState.unansweredRounds(this@AlarmService, alarmId),
                        pastCutoff = SnoozeCutoff.reached(
                            snoozeCutoffAt(missedAlarm, currentScheduledAt, testRun),
                            System.currentTimeMillis()
                        )
                    )
                ) {
                    // Detach job reference before delegating to snoozeAlarm so
                    // snoozeAlarm's autoSilenceJob?.cancel() cannot cancel this
                    // coroutine mid-transition.
                    autoSilenceJob = null
                    withContext(NonCancellable) {
                        recordIncident(
                            type = AlarmIncidentEvent.TYPE_AUTO_SILENCE,
                            status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                            reasonCode = "AUTO_SNOOZED_AFTER_${autoSilenceMinutes}_MINUTES",
                            source = "AlarmService",
                            testRun = false
                        )
                        snoozeAlarm(
                            alarmId = alarmId,
                            testRun = false,
                            userInitiated = false
                        )
                    }
                    return@launch
                }
                if (missedAlarm != null && !testRun) {
                    // Once the auto-silence delay elapses the outcome IS "missed".
                    // A dismiss arriving at this exact instant can cancel
                    // serviceScope (onDestroy -> serviceScope.cancel()) and drop
                    // these writes half-finished. NonCancellable guarantees the
                    // missed event, incident, webhook, broadcast, notification,
                    // and repeat-missed state all land atomically before teardown.
                    withContext(NonCancellable) {
                        recordEvent(
                            missedAlarm,
                            com.sysadmindoc.alarmclock.data.local.entity.AlarmEvent.ACTION_MISSED,
                            testRun = testRun
                        )
                        recordIncident(
                            type = AlarmIncidentEvent.TYPE_AUTO_SILENCE,
                            status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                            reasonCode = "AUTO_SILENCED_AFTER_${autoSilenceMinutes}_MINUTES",
                            source = "AlarmService",
                            testRun = testRun
                        )
                        outcomes.fireWebhook(
                            testRun = testRun,
                            event = WebhookEvent.AlarmMissed,
                            alarm = missedAlarm,
                            timeFormatted = wireAlarmTime(missedAlarm),
                            scheduledForMillis = currentScheduledAt.takeIf { it > 0L },
                            fireId = currentFireId
                        )
                        showMissedNotification(missedAlarm, autoSilenceMinutes)
                        // v1.4.0/v1.15.20: Repeat missed alarms — record the alarm
                        // id / timestamp so MissedAlarmUnlockReceiver can re-fire
                        // when the user unlocks or unplugs soon after.
                        if (settings.repeatMissedAlarms) {
                            recordMissedAlarmForReplay(missedAlarm.id)
                        }
                    }
                }
                clearAlarmRuntimeState(alarmId, testRun)
                currentSnoozeCount = 0
                currentAlarmId = -1
                activeAlarm.set(null)
                outcomes.finishOccurrence(testRun, alarmId, currentScheduledAt, currentWakeConfirmRefireCount > 0)
                stopAlarmPlayback()
                leaveForeground()
                stopSelf()
            }
        }

        followSnoozeCutoff(alarm, fireId)

        // A delayed sound starts its backup itself, once it plays.
        if (soundDelayMillis == 0L) startBackupSound(alarm)

        // v1.2.0: Flashlight strobe
        if (flashlightJob == null) strobe?.let(::startFlashlightStrobe)

        // v1.2.0: Guardian Angel — schedule emergency contact call if not dismissed.
        // A test never calls or texts anyone.
        if (!testRun) GuardianCountdown.start(applicationContext, alarm, soundDelayMillis)
    }

    /**
     * Keeps quiet for [waitMillis], then plays the alarm and counts its backup
     * sound from there. [onlySignal] is the flash when nothing vibrates: if it
     * stops (another app took the camera), the sound starts right away.
     */
    private fun holdSound(alarm: Alarm, fireId: String, waitMillis: Long, onlySignal: Job?) {
        runCatching { wakeLock?.acquire(WAKE_LOCK_MILLIS + waitMillis) }
        // Says why nothing was heard, for whoever reads the log.
        recordIncidentAsync(
            type = AlarmIncidentEvent.TYPE_AUDIO,
            status = AlarmIncidentEvent.STATUS_REQUESTED,
            reasonCode = AlarmSoundDelay.REASON_DELAYED,
            source = "AlarmService"
        )
        updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
        AlarmSoundDelay.begin(alarm.id, System.currentTimeMillis() + waitMillis)
        soundDelayJob?.cancel()
        soundDelayJob = serviceScope.launch {
            AlarmSoundDelay.await(waitMillis, onlySignal)
            if (currentFireId != fireId) return@launch
            AlarmSoundDelay.end()
            streamVolume?.beginRing()
            startAudio(alarm, fireId)
            startBackupSound(alarm)
        }
    }

    /** v1.2.0: Backup sound escalation, counted from the moment the sound started. */
    private fun startBackupSound(alarm: Alarm) {
        if (alarm.backupSoundEnabled && !AlarmHapticController.usesMutedAlarmAudio(alarm)) {
            backupSoundJob?.cancel()
            backupSoundJob = serviceScope.launch {
                // #74: the delay counts from the end of the gradual fade-in,
                // not from the start of the ring. Counted from the start, the
                // default 60 s fade with the default 40 s delay was cut short
                // by a jump to maximum, so the user's volume and fade never
                // stood.
                AlarmVolumeEscalation.awaitDelayAfterFade(alarm.backupSoundDelaySec * 1000L) { volumeJob }
                // Escalate: climb the system stream to max and make sure a
                // tone is playing.
                // On a phone call the stream still climbs, so the alarm is
                // loud once the call ends, but the player stays turned down.
                recordIncident(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "BACKUP_SOUND_ESCALATED",
                    source = "AlarmService"
                )
                playbackRampGain = 1f
                applyPlaybackGain()
                // Raising STREAM_ALARM does nothing when this service owns no
                // player: a Spotify alarm plays on the other app's stream and
                // this one returns without a player at all, so the escalation
                // that exists to rescue a silent ring was itself silent. Start
                // the tone the comment always promised.
                //
                // Two alarms are left alone. One the user deliberately set to
                // silent, matching the gate in startAudio. And a delegated
                // alarm that is audibly playing somewhere else: this escalation
                // is for a ring that produced no sound, not a second tone on
                // top of the music the user chose.
                val ringIsSilent = alarm.ringtoneUri == "silent"
                if (alarmPlayback == null && !ringIsSilent && otherAppPlaybackStreams() == 0) {
                    // The ring is already past its fade, so the rescue tone
                    // starts at full player gain instead of fading in again.
                    startMedia3DefaultFallback(alarm.copy(gradualVolumeSeconds = 0))
                }
                // #74: one step at a time instead of a jump to maximum.
                streamVolume?.riseToMax(AlarmStreamVolume.ESCALATION_RISE_MILLIS)
            }
        }
    }

    /**
     * v1.5.4: Synchronous foreground promotion with a minimal notification so
     * Android 14+'s 5-second startForeground() deadline is always met. The
     * real labelled notification replaces this via NotificationManager.notify()
     * once the alarm row has been fetched from Room.
     */
    private fun startForegroundWithPlaceholder() {
        // compareAndSet ensures only one caller wins the foreground transition;
        // a concurrent ACTION_START_ALARM (rare but possible if the AlarmReceiver
        // re-fires while we're still tearing down) won't double-start.
        if (!isForeground.compareAndSet(false, true)) return
        try {
            val placeholder = placeholderNotification(
                this,
                AlarmFireDismissContract.firingPendingIntent(
                    this, currentAlarmId, currentScheduledAt, currentFireId, currentIsTest
                ),
                appOpen = appOpenForRingingPost()
            )
            RingForeground.start(this, NOTIFICATION_ID, placeholder)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_FOREGROUND_PROMOTION,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "PLACEHOLDER_FOREGROUND_STARTED",
                source = "AlarmService"
            )
        } catch (e: Exception) {
            // Roll back the flag on failure so a subsequent retry can try again
            // (instead of pretending we already foregrounded).
            isForeground.set(false)
            // ForegroundServiceStartNotAllowedException can surface if the app
            // is background-restricted at fire time. The AlarmManager exact
            // alarm guarantee makes this very rare; log and continue.
            Log.w(TAG, "Failed to foreground service with placeholder", e)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_FOREGROUND_PROMOTION,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "PLACEHOLDER_FOREGROUND_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
        }
    }

    private fun leaveForeground() {
        if (isForeground.compareAndSet(true, false)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        swipeWatcher.stop()
        notifiedAlarm = null
        // It can be up with no foreground service behind it, left by an
        // earlier run of this service or by the fallback screen.
        unprotectedAlarm.set(null)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        FiringScreenPresence.ringEnded(currentFireId)
    }

    /**
     * Android stops a service it kept out of the foreground about a minute
     * after the app leaves the screen, and an unanswered ring went quiet with
     * it. The backup tone takes over, and opening its screen rings again.
     */
    private fun handOverUnprotectedRing() {
        val alarm = unprotectedAlarm.getAndSet(null) ?: return
        if (currentIsTest) {
            getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            return
        }
        releaseActiveAlarm(currentFireId)
        AlarmFullScreenFallback.post(
            context = this,
            alarm = alarm,
            scheduledAt = currentScheduledAt,
            fireId = currentFireId,
            hideLabel = preferencesManager.getCachedSettings().hideAlarmLabelsOnPublicSurfaces,
            wakeConfirmRefireCount = currentWakeConfirmRefireCount
        )
    }

    private fun buildAlarmNotification(
        alarm: Alarm,
        forceFullScreen: Boolean = false,
        putBack: Boolean = false
    ): Notification {
        if (!putBack) notifiedAlarm = alarm
        val testRun = currentIsTest
        val fullScreenPi = AlarmFireDismissContract.firingPendingIntent(
            this, alarm.id, currentScheduledAt, currentFireId, testRun
        )

        // A test's buttons go to the test receiver, which records nothing.
        val snoozePi = if (testRun) {
            AlarmTestRun.actionPendingIntent(
                this, AlarmTestRun.ACTION_SNOOZE, alarm.id, currentScheduledAt, currentFireId
            )
        } else {
            val snoozeIntent = Intent(this, SnoozeReceiver::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, currentScheduledAt)
                putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, currentFireId)
            }
            PendingIntent.getBroadcast(
                this, alarm.id.toInt() + 10000, snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val dismissPi = if (testRun) {
            AlarmTestRun.actionPendingIntent(
                this, AlarmTestRun.ACTION_DISMISS, alarm.id, currentScheduledAt, currentFireId
            )
        } else {
            val dismissIntent = Intent(this, DismissReceiver::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, currentScheduledAt)
                putExtra(AlarmScheduler.EXTRA_ALARM_FIRE_ID, currentFireId)
            }
            PendingIntent.getBroadcast(
                this, alarm.id.toInt() + 20000, dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val timeText = displayAlarmTime(alarm)
        val hideLabel = preferencesManager.getCachedSettings().hideAlarmLabelsOnPublicSurfaces
        val now = System.currentTimeMillis()
        val cutoffAt = snoozeCutoffAt(alarm, currentScheduledAt, testRun)

        return NotificationCompat.Builder(this, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(
                AlarmNotificationSemantics.styled(
                    text = getString(if (testRun) R.string.alarm_test_notification_title else R.string.notif_alarm_title),
                    urgency = if (testRun) AlarmNotificationSemantics.Urgency.CAUTION else AlarmNotificationSemantics.Urgency.DANGER
                )
            )
            .setContentText(
                if (currentFireId.isNotEmpty() && screenBlockedFireId == currentFireId) {
                    getString(R.string.notif_alarm_screen_blocked_text)
                } else {
                    AlarmPublicText.firingNotificationText(
                        context = this,
                        label = alarm.label,
                        fallbackTime = timeText,
                        hideLabel = hideLabel
                    )
                }
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(ALARM_NOTIFICATION_COLOR)
            .setColorized(true)
            .setRingingScreen(fullScreenPi, appOpen = putBack || appOpenForRingingPost(forceFullScreen))
            .setDeleteIntent(swipeWatcher.deleteIntent())
            .setOngoing(true)
            .setAutoCancel(false)
            .apply {
                if (putBack) setPutBack()
                // Dropped once no snooze is left, by count or by the cutoff, or
                // when snooze is switched off for this alarm: the notification
                // must not offer what the screen refuses, nor call it Snooze
                // when all it would do is end the alarm.
                if (SnoozeCapPolicy.outcomeFor(alarm, currentSnoozeCount, SnoozeCutoff.reached(cutoffAt, now)) ==
                    SnoozeCapOutcome.SNOOZE
                ) {
                    addAction(
                        R.drawable.ic_alarm,
                        cutoffAt
                            ?.takeIf { SnoozeCutoff.snoozeEnd(alarm, currentSnoozeCount + 1, now, it) == it }
                            ?.let {
                                getString(
                                    R.string.firing_snooze_until_time,
                                    AlarmTimeFormatter.format(it, preferencesManager.getCachedSettings().is24HourFormat)
                                )
                            }
                            ?: SnoozeLength.wholeHours(alarm.snoozeDurationMinutes)
                                ?.let { hours -> getString(R.string.notif_snooze_action_hours, hours) }
                            ?: getString(R.string.notif_snooze_action, alarm.snoozeDurationMinutes),
                        snoozePi
                    )
                }
                // An alarm that gates dismissal behind a challenge or a location
                // must not hand out a one-tap Dismiss from the shade: that
                // skipped the gate entirely. Tapping the notification opens the
                // firing screen, which is where the gate (and its accessibility
                // bypass timer) lives, so the alarm can always still be stopped.
                if (!SnoozeCapPolicy.hasDismissGate(alarm)) {
                    addAction(
                        R.drawable.ic_alarm,
                        getString(R.string.notif_dismiss_action),
                        dismissPi
                    )
                }
                if (testRun) {
                    addAction(
                        R.drawable.ic_alarm,
                        getString(R.string.alarm_test_end),
                        AlarmTestRun.actionPendingIntent(
                            this@AlarmService,
                            AlarmTestRun.ACTION_END,
                            alarm.id,
                            currentScheduledAt,
                            currentFireId
                        )
                    )
                }
            }
            .build()
    }

    /**
     * Whether a ringing post goes without the full-screen intent, remembered
     * for the checks that follow it. Another app on top, Spotify included,
     * means the app isn't open.
     */
    private fun appOpenForRingingPost(forceFullScreen: Boolean = false): Boolean =
        (!forceFullScreen && appOnScreen()).also { postedWithoutFullScreen = it }

    /**
     * Re-posts the ongoing alarm notification so its actions match the current
     * snooze state. The alarm keeps ringing throughout.
     */
    private fun refreshFiringNotification(alarm: Alarm, forceFullScreen: Boolean = false) {
        runCatching {
            val notification = buildAlarmNotification(alarm, forceFullScreen)
            if (unprotectedAlarm.get() != null) {
                RingForeground.postAlone(this, NOTIFICATION_ID, notification)
            } else {
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
            }
        }
    }

    /**
     * When the ring due at [scheduledAt] may no longer be snoozed, or null. A
     * test rings at any time of day, so the alarm's cutoff says nothing about it.
     */
    private fun snoozeCutoffAt(alarm: Alarm, scheduledAt: Long, testRun: Boolean): Long? =
        if (testRun) null else AlarmRuntimeState.snoozeCutoffAt(this, alarm, scheduledAt)

    /**
     * The notification's Snooze button says when it ends once the cutoff trims
     * it, and goes when the cutoff comes. Nothing else posts it again mid-ring.
     */
    private fun followSnoozeCutoff(alarm: Alarm, fireId: String) {
        snoozeCutoffJob?.cancel()
        val cutoffAt = snoozeCutoffAt(alarm, currentScheduledAt, currentIsTest) ?: return
        snoozeCutoffJob = serviceScope.launch {
            listOf(alarm.snoozeDurationMinutes * 60_000L, 0L).forEach { lead ->
                val wait = cutoffAt - lead - System.currentTimeMillis()
                if (wait <= 0L) return@forEach
                kotlinx.coroutines.delay(wait)
                if (currentFireId != fireId) return@launch
                refreshFiringNotification(alarm)
            }
        }
    }

    /** The user swiped the notification away while the alarm still rings. */
    private fun putNotificationBack() {
        val alarm = notifiedAlarm?.takeIf { it.id == currentAlarmId } ?: return
        val nm = getSystemService(NotificationManager::class.java)
        runCatching { nm.notify(NOTIFICATION_ID, buildAlarmNotification(alarm, putBack = true)) }
        // A dismissal on another thread may have taken it down just before.
        if (notifiedAlarm == null) nm.cancel(NOTIFICATION_ID)
    }

    private fun activateAlarmMediaSession(reasonCode: String) {
        val session = mediaSession ?: run {
            MediaSession(this, "AlarmClockXtremeAlarm").also { created ->
                mediaSession = created
            }
        }
        try {
            session.isActive = true
            updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "MEDIA_SESSION_ACTIVE_$reasonCode",
                source = "AlarmService"
            )
        } catch (e: Exception) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "MEDIA_SESSION_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
        }
    }

    private fun updateAlarmMediaSessionState(state: Int) {
        val session = mediaSession ?: return
        val speed = if (state == PlaybackState.STATE_PLAYING) 1f else 0f
        try {
            val playbackState = PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_STOP)
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, speed)
                .build()
            session.setPlaybackState(playbackState)
        } catch (e: Exception) {
            Log.w(TAG, "MediaSession playback state update failed", e)
        }
    }

    private fun releaseAlarmMediaSession() {
        val session = mediaSession ?: return
        try {
            updateAlarmMediaSessionState(PlaybackState.STATE_STOPPED)
            session.isActive = false
            session.release()
        } catch (e: Exception) {
            Log.w(TAG, "MediaSession release failed", e)
        } finally {
            mediaSession = null
        }
    }

    private fun restoreBackupSoundVolume() {
        // Ends the ring's hold on STREAM_ALARM. Null means neither the
        // escalation nor the raise from zero moved it, so there is nothing
        // to put back.
        val restored = streamVolume?.endRing() ?: return
        restored.onSuccess {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "BACKUP_SOUND_VOLUME_RESTORED",
                source = "AlarmService"
            )
        }.onFailure { e ->
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "BACKUP_SOUND_VOLUME_RESTORE_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
        }
    }

    /**
     * The opt-in volume lock (#67): while the alarm rings, a turned-down
     * alarm stream goes back to the ring's level. It holds off while a
     * challenge has the sound ducked or a call has it turned down, and stops with
     * the ring in [stopAlarmPlayback].
     */
    private fun startVolumeLock() {
        if (!preferencesManager.getCachedSettings().alarmVolumeLockEnabled) return
        if (volumeLockJob?.isActive == true) return
        val volume = streamVolume ?: return
        volumeLockJob = serviceScope.launch {
            AlarmVolumeLock.hold(
                volume,
                paused = { challengeAudioDuckingActive || phoneCallActive }
            )
        }
    }

    private fun startAudio(alarm: Alarm, fireId: String = currentFireId) {
        // Silent mode - skip audio entirely
        if (alarm.ringtoneUri == "silent" || AlarmHapticController.usesMutedAlarmAudio(alarm)) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "SILENT_OR_HAPTIC_ONLY",
                source = "AlarmService"
            )
            updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
            return
        }

        // v1.11.2 (roadmap N2): Watch for in-progress / incoming calls so the
        // alarm audio can step out of the way without tearing down the rest
        // of the alarm. No-op on silent / haptic-only paths (we returned
        // above) and on tablets without telephony.
        registerCallObserver()
        MorningAnnouncement.stop()
        requestAlarmAudioFocus()
        if (AlarmAudioDirector.shouldRaiseStreamFromZero(alarm)) {
            if (streamVolume?.ensureAudibleIfZero() == true) {
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "STREAM_ALARM_RAISED_FROM_ZERO",
                    source = "AlarmService"
                )
            }
        }
        startVolumeLock()
        if (alarm.speakLabelWhileRinging) nameSpeaker.start { nameToSpeak(alarm) }

        // v1.5.1: Re-entry guard — the internet-radio error path re-calls
        // startAudio on serviceScope; without this, a transient failure
        // during the default-fallback path could recurse and leak
        // playback instances. The guard is released when the method returns.
        if (!audioStarting.compareAndSet(false, true)) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "AUDIO_START_REENTRY_SKIPPED",
                source = "AlarmService"
            )
            return
        }
        try {
            val pooledAlarm = AlarmAudioDirector.resolvePooledFallback(alarm)
            val spotifyInstalled = runCatching {
                val uri = SpotifyUriNormalizer.normalize(pooledAlarm.spotifyUri).orEmpty()
                uri.isNotBlank() && SpotifyLauncher.viewIntent(Uri.parse(uri)).resolveActivity(packageManager) != null
            }.getOrDefault(false)
            when (val source = AlarmAudioDirector.selectSource(pooledAlarm, spotifyInstalled = spotifyInstalled)) {
                AlarmAudioSource.SilentOrHapticOnly -> Unit
                is AlarmAudioSource.Spotify -> {
                    try {
                        val spotifyIntent = SpotifyLauncher.viewIntent(Uri.parse(source.normalizedUri))
                        val streamsAtLaunch = otherAppPlaybackStreams()
                        updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
                        recordIncidentAsync(
                            type = AlarmIncidentEvent.TYPE_AUDIO,
                            status = AlarmIncidentEvent.STATUS_REQUESTED,
                            reasonCode = "SPOTIFY_DELEGATED",
                            source = "AlarmService"
                        )
                        launchSpotify(pooledAlarm, fireId, spotifyIntent, streamsAtLaunch)
                        return
                    } catch (_: Exception) {
                        // Spotify unavailable or URI invalid — fall through to Media3 audio.
                        startMedia3AudioInternal(pooledAlarm.copy(spotifyUri = ""))
                    }
                }
                is AlarmAudioSource.InternetRadio -> {
                    if (!startMedia3Radio(pooledAlarm, source.httpsUrl)) {
                        startMedia3Tone(pooledAlarm, firstChoiceTone(pooledAlarm))
                    }
                }
                is AlarmAudioSource.Ringtone -> {
                    val effectiveAlarm = if (source.fromPool) {
                        pooledAlarm.copy(ringtoneUri = source.ringtoneUri)
                    } else {
                        pooledAlarm
                    }
                    startMedia3Tone(effectiveAlarm, firstChoiceTone(effectiveAlarm), poolEntries = source.poolEntries)
                }
            }
        } finally {
            audioStarting.set(false)
        }
    }

    /**
     * commit(), not apply(): this marker has to outlive the process. The whole
     * point of it is that MissedAlarmUnlockReceiver finds it after this service
     * is gone, and a queued write that never flushed loses the missed alarm.
     */
    @SuppressLint("ApplySharedPref")
    private fun recordMissedAlarmForReplay(missedAlarmId: Long) {
        getSharedPreferences("missed_alarm_state", MODE_PRIVATE)
            .edit()
            .putLong("last_missed_at", System.currentTimeMillis())
            .putLong("last_missed_id", missedAlarmId)
            .commit()
    }

    private fun startMedia3AudioInternal(alarm: Alarm) {
        val radioUrl = alarm.internetRadioUrl.trim()
        // https only: cleartext is blocked at this targetSdk, so an http stream
        // would stall until the watchdog escalated instead of failing fast.
        if (radioUrl.startsWith("https://", ignoreCase = true)) {
            if (startMedia3Radio(alarm, radioUrl)) {
                return
            }
        }

        startMedia3Tone(alarm, firstChoiceTone(alarm))
    }

    private fun startMedia3Radio(alarm: Alarm, radioUrl: String): Boolean {
        return try {
            var playbackRef: AlarmPlaybackPlayer? = null
            val playbackStarted = AtomicBoolean(false)
            // Whatever ends the stream, the alarm would go on without a sound.
            fun radioStopped(reasonCode: String) {
                cancelPlaybackWatchdog()
                playbackRef?.let { releasePlaybackIfCurrent(it) }
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = reasonCode,
                    source = "AlarmService"
                )
                serviceScope.launch {
                    // Dismissed or snoozed in the meantime.
                    if (currentAlarmId == alarm.id) escalateMedia3PlaybackFailure(alarm)
                }
            }
            val playback = createMedia3Playback(
                mediaItem = MediaItem.fromUri(radioUrl),
                audioAttributes = AlarmAudioRouting.media3AlarmMusicAttributes(),
                repeatMode = Player.REPEAT_MODE_OFF,
                initialVolume = alarmPlaybackGain(
                    onCall = phoneCallActive,
                    challengeDuckingActive = challengeAudioDuckingActive,
                    challengeDuckPercent = challengeAudioDuckPercent,
                    rampGain = 1f
                ),
                onReady = {
                    playbackStarted.set(true)
                    cancelPlaybackWatchdog()
                    updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
                    recordIncidentAsync(
                        type = AlarmIncidentEvent.TYPE_AUDIO,
                        status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                        reasonCode = "MEDIA3_INTERNET_RADIO_STARTED",
                        source = "AlarmService"
                    )
                    if (alarm.overrideSystemVolume) {
                        setConfiguredAlarmStreamVolume(alarm)
                    }
                    playbackRampGain = 1f
                    applyPlaybackGain()
                },
                // A station that hangs up, or a link to a file that ran out.
                onEnded = { radioStopped("MEDIA3_INTERNET_RADIO_ENDED") },
                onError = { error ->
                    radioStopped("MEDIA3_INTERNET_RADIO_ERROR_${error.javaClass.simpleName}")
                }
            )
            playbackRef = playback
            alarmPlayback = playback
            armMedia3PlaybackWatchdog(alarm, playback, playbackStarted)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "MEDIA3_INTERNET_RADIO_PREPARING",
                source = "AlarmService"
            )
            true
        } catch (e: Exception) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "MEDIA3_INTERNET_RADIO_SETUP_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
            try { alarmPlayback?.stopAndRelease() } catch (_: Exception) {}
            alarmPlayback = null
            false
        }
    }

    private fun startMedia3Tone(
        alarm: Alarm,
        uri: Uri,
        poolEntries: List<String> = AlarmAudioDirector.parseRingtonePool(alarm.ringtonePool)
    ) {
        try {
            val rotatePoolOnEnd = poolEntries.size >= 2 && !alarm.dismissAtRingtoneEnd
            val tonePlan = AlarmAudioDirector.planMedia3Tone(
                alarm = alarm,
                onCall = phoneCallActive,
                challengeDuckingActive = challengeAudioDuckingActive,
                challengeDuckPercent = challengeAudioDuckPercent,
                rotatePoolOnEnd = rotatePoolOnEnd
            )
            val fadeInMs = tonePlan.fadeInMs
            val initialVolume = tonePlan.initialGain
            // Cancel any prior fade-in job unconditionally before starting a
            // new track (e.g. Track 2 of a rotating ringtone pool with
            // gradualVolumeSeconds = 0) so Track 1's fade cannot overwrite
            // Track 2's full volume.
            volumeJob?.cancel()
            playbackRampGain = tonePlan.initialRampGain
            var playbackRef: AlarmPlaybackPlayer? = null
            val playbackStarted = AtomicBoolean(false)
            val playback = createMedia3Playback(
                mediaItem = MediaItem.fromUri(AlarmToneFallback.forMedia3(this, uri)),
                audioAttributes = AlarmAudioRouting.media3AlarmSonificationAttributes(),
                repeatMode = tonePlan.repeatMode,
                initialVolume = initialVolume,
                onReady = {
                    playbackStarted.set(true)
                    cancelPlaybackWatchdog()
                    seekToRandomPoolOffset(alarm, playbackRef)
                    if (alarm.overrideSystemVolume) {
                        setConfiguredAlarmStreamVolume(alarm)
                    }
                    applyPlaybackGain()
                    updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
                    recordIncidentAsync(
                        type = AlarmIncidentEvent.TYPE_AUDIO,
                        status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                        reasonCode = "MEDIA3_PLAYER_STARTED",
                        source = "AlarmService"
                    )
                },
                onEnded = {
                    if (alarm.dismissAtRingtoneEnd) {
                        val id = currentAlarmId
                        if (id != -1L) {
                            val runIsTest = currentIsTest
                            serviceScope.launch { dismissAlarm(id, testRun = runIsTest) }
                        }
                    } else if (rotatePoolOnEnd && currentAlarmId == alarm.id) {
                        val expectedAlarmId = alarm.id
                        val finishedUri = uri.toString()
                        val finishedRef = playbackRef
                        serviceScope.launch {
                            if (currentAlarmId != expectedAlarmId || alarmPlayback !== finishedRef) return@launch
                            val nextUriString = AlarmAudioDirector.pickNextPoolEntry(
                                pool = poolEntries,
                                excludeUri = finishedUri
                            )
                            val nextUri = nextUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
                            if (nextUri != null) {
                                cancelPlaybackWatchdog()
                                finishedRef?.let { releasePlaybackIfCurrent(it) }
                                recordIncidentAsync(
                                    type = AlarmIncidentEvent.TYPE_AUDIO,
                                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                                    reasonCode = "MEDIA3_POOL_TRACK_ADVANCED",
                                    source = "AlarmService"
                                )
                                // Subsequent tracks in a rotating pool keep full
                                // volume instead of re-running the initial fade-in.
                                startMedia3Tone(
                                    alarm = alarm.copy(ringtoneUri = nextUriString, gradualVolumeSeconds = 0),
                                    uri = nextUri,
                                    poolEntries = poolEntries
                                )
                            } else {
                                escalateMedia3PlaybackFailure(alarm)
                            }
                        }
                    }
                },
                onError = { error ->
                    cancelPlaybackWatchdog()
                    playbackRef?.let { releasePlaybackIfCurrent(it) }
                    recordIncidentAsync(
                        type = AlarmIncidentEvent.TYPE_AUDIO,
                        status = AlarmIncidentEvent.STATUS_FAILED,
                        reasonCode = "MEDIA3_PLAYER_FAILED_${error.javaClass.simpleName}",
                        source = "AlarmService"
                    )
                    escalateMedia3PlaybackFailure(alarm)
                }
            )
            playbackRef = playback
            alarmPlayback = playback
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = "MEDIA3_PLAYER_PREPARING",
                source = "AlarmService"
            )

            // If the player never reaches READY (for example, a stream stuck
            // buffering with no onPlayerError), escalate before the delayed
            // backup-sound timer gets a chance to fire.
            armMedia3PlaybackWatchdog(alarm, playback, playbackStarted)

            if (fadeInMs > 0) {
                // One fade at a time: a fallback tone's fade replaces the one
                // before it instead of racing it for the gain (#74).
                volumeJob?.cancel()
                volumeJob = serviceScope.launch {
                    val steps = 50
                    val stepDelay = fadeInMs / steps
                    for (i in 1..steps) {
                        delay(stepDelay)
                        val volume = i.toFloat() / steps
                        playbackRampGain = volume
                        applyPlaybackGain()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start Media3 alarm sound; falling back to default tone", e)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "MEDIA3_PLAYER_SETUP_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
            try { alarmPlayback?.stopAndRelease() } catch (_: Exception) {}
            alarmPlayback = null
            escalateMedia3PlaybackFailure(alarm)
        }
    }

    private fun armMedia3PlaybackWatchdog(
        alarm: Alarm,
        playback: AlarmPlaybackPlayer,
        playbackStarted: AtomicBoolean
    ) {
        cancelPlaybackWatchdog()
        playbackWatchdogJob = AlarmAudioDirector.launchMedia3StallWatchdog(
            scope = serviceScope,
            timeoutMs = PLAYBACK_START_TIMEOUT_MS,
            isPlaybackStarted = { playbackStarted.get() },
            isStillCurrent = {
                AlarmAudioDirector.shouldEscalateMedia3Stall(
                    playbackStarted = playbackStarted.get(),
                    currentAlarmId = currentAlarmId,
                    expectedAlarmId = alarm.id,
                    isCurrentPlayback = alarmPlayback === playback
                )
            },
            onStall = {
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = "MEDIA3_PLAYER_STALL_TIMEOUT",
                    source = "AlarmService"
                )
                releasePlaybackIfCurrent(playback)
                escalateMedia3PlaybackFailure(alarm)
            }
        )
    }

    /**
     * How many streams other than our own alarm are playing right now.
     *
     * `isMusicActive` alone is not proof Spotify started: a podcast or
     * white-noise app the user fell asleep to keeps it true, and the alarm
     * would stay silent while the watchdog congratulated itself. Counting
     * active playback configurations lets a *new* stream be distinguished from
     * one that was already running.
     */
    private fun otherAppPlaybackStreams(): Int {
        val audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return 0
        return AlarmAudioRouting.otherAppPlaybackStreams(audioManager)
    }

    /**
     * Opens Spotify once the ringing screen is up, then nudges it with a PLAY
     * key if it opened without playing (see [SpotifyLauncher]). The watchdog is
     * armed at the launch itself, so its 8 s stay inside Android's background
     * start grace period for bringing the ringing screen back.
     */
    private fun launchSpotify(
        alarm: Alarm,
        fireId: String,
        spotifyIntent: android.content.Intent,
        streamsAtLaunch: Int
    ) {
        val stillRinging = { currentAlarmId == alarm.id && currentFireId == fireId }
        val launcher = SpotifyLauncher(
            screenShowing = { FiringScreenPresence.isShowing(fireId) },
            stillRinging = stillRinging,
            launch = { startActivity(spotifyIntent) },
            playbackStarted = { otherAppPlaybackStreams() > streamsAtLaunch },
            sendPlayKey = { SpotifyLauncher.playKeyIntents().forEach(::sendBroadcast) }
        )
        spotifyLaunchJob?.cancel()
        spotifyLaunchJob = serviceScope.launch {
            if (launcher.awaitScreenThenLaunch() == SpotifyLauncher.Launch.NOT_LAUNCHED) return@launch
            if (postedWithoutFullScreen && stillRinging()) {
                // Spotify now covers the ringing screen, which is expected, so
                // drop the first-launch check and keep the card up over
                // Spotify. The app is still in front for a moment, hence the
                // forced full-screen intent. Later posts get one anyway while
                // Spotify is on top.
                spotifyForcedFullScreen = true
                // A ring that took over between the check and the flag clears
                // the flag at its start, so put that back.
                if (!stillRinging()) {
                    spotifyForcedFullScreen = false
                    return@launch
                }
                firingScreenCheckJob?.cancel()
                refreshFiringNotification(alarm, forceFullScreen = true)
            }
            // Delegation is a promise, not proof. A background-activity start
            // can be refused without throwing, and Spotify can open without
            // playing (logged out, offline, free tier). Either way the alarm
            // would be completely silent, so watch for real playback and fall
            // back if none arrives.
            armSpotifyPlaybackWatchdog(alarm, fireId, streamsAtLaunch)
            if (launcher.nudgeIfSilent()) {
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "SPOTIFY_PLAY_NUDGED",
                    source = "AlarmService"
                )
            }
        }
    }

    /**
     * Falls back to the in-app tone when nothing is actually playing a few
     * seconds after Spotify was handed the alarm.
     */
    private fun armSpotifyPlaybackWatchdog(alarm: Alarm, fireId: String, streamsAtLaunch: Int) {
        // A ring that was taken over must not cancel or run the newer ring's
        // watchdog, a test's late one included.
        if (currentFireId != fireId) return
        cancelPlaybackWatchdog()
        playbackWatchdogJob = AlarmAudioDirector.launchSpotifyWatchdog(
            scope = serviceScope,
            timeoutMs = PLAYBACK_START_TIMEOUT_MS,
            evaluate = {
                val audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager
                AlarmAudioDirector.evaluateSpotifyWatchdog(
                    currentFireId = currentFireId,
                    expectedFireId = fireId,
                    hasInAppPlayback = alarmPlayback != null,
                    audioManagerAvailable = audioManager != null,
                    otherAppStreamsNow = if (audioManager != null) otherAppPlaybackStreams() else 0,
                    streamsAtLaunch = streamsAtLaunch
                )
            },
            onConfirmed = {
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "SPOTIFY_PLAYBACK_CONFIRMED",
                    source = "AlarmService"
                )
            },
            onFallback = {
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = "SPOTIFY_FALLBACK",
                    source = "AlarmService"
                )
                startMedia3DefaultFallback(alarm)
                bringFiringScreenBack(alarm)
                confirmFiringScreenShown(alarm, fireId, afterSpotify = true)
            }
        )
    }

    /**
     * A blocked background launch doesn't throw, so look a moment later. If
     * the ringing screen still isn't up, re-post the notification so its card
     * alerts again and tapping it opens the screen. After the Spotify fallback
     * the post also says why. A screen that came back over Spotify lets its
     * card time out again.
     */
    private fun confirmFiringScreenShown(alarm: Alarm, fireId: String, afterSpotify: Boolean) {
        // A ring that was taken over must not cancel the newer ring's check.
        if (currentFireId != fireId) return
        firingScreenCheckJob?.cancel()
        firingScreenCheckJob = serviceScope.launch {
            delay(FiringScreenPresence.RELAUNCH_CHECK_DELAY_MS)
            val stillRinging = currentAlarmId == alarm.id && currentFireId == fireId
            // The first launch only needs the screen to have come up. Leaving
            // it a second later is the user's choice, not a refused launch.
            val outcome = if (afterSpotify) {
                FiringScreenPresence.relaunchOutcome(stillRinging, fireId)
            } else {
                FiringScreenPresence.firstLaunchOutcome(stillRinging, fireId)
            }
            when (outcome) {
                FiringScreenPresence.RelaunchOutcome.BLOCKED -> {
                    if (afterSpotify) screenBlockedFireId = fireId
                    refreshFiringNotification(alarm)
                }
                FiringScreenPresence.RelaunchOutcome.RETURNED -> if (afterSpotify && spotifyForcedFullScreen) {
                    spotifyForcedFullScreen = false
                    refreshFiringNotification(alarm)
                }
                FiringScreenPresence.RelaunchOutcome.MOOT -> Unit
            }
            // The ringing screen logs its own start, so the first launch only
            // logs a screen that never showed.
            val reasonCode = when {
                afterSpotify -> outcome.reasonCode
                outcome == FiringScreenPresence.RelaunchOutcome.BLOCKED -> "FIRING_SCREEN_NOT_SHOWN"
                else -> null
            } ?: return@launch
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH,
                status = if (outcome == FiringScreenPresence.RelaunchOutcome.RETURNED) {
                    AlarmIncidentEvent.STATUS_SUCCEEDED
                } else {
                    AlarmIncidentEvent.STATUS_FAILED
                },
                reasonCode = reasonCode,
                source = "AlarmService"
            )
        }
    }

    /**
     * Spotify took the screen when it was handed the alarm. When it never
     * plays (often it is sitting on its login page), the backup tone rings
     * behind Spotify's screen, so put the ringing screen back on top where
     * Dismiss and Snooze are. Same alarm and same test flag, so the
     * singleInstance screen only comes forward and keeps its state.
     */
    private fun bringFiringScreenBack(alarm: Alarm) {
        val firingIntent = AlarmFireDismissContract.firingActivityIntent(
            context = this,
            alarmId = alarm.id,
            scheduledAt = currentScheduledAt,
            fireId = currentFireId,
            testRun = currentIsTest
        )
        try {
            startActivity(firingIntent)
        } catch (e: Exception) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "SPOTIFY_FALLBACK_SCREEN_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
        }
    }

    private fun recordDisplayMove(displayId: Int, failure: Exception?) {
        val display = if (displayId == Display.DEFAULT_DISPLAY) "MAIN_DISPLAY" else "COVER_DISPLAY"
        recordIncidentAsync(
            type = AlarmIncidentEvent.TYPE_ACTIVITY_LAUNCH,
            status = if (failure == null) AlarmIncidentEvent.STATUS_REQUESTED else AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = if (failure == null) "${display}_LAUNCHED" else "${display}_FAILED_${failure.javaClass.simpleName}",
            source = "AlarmService"
        )
    }

    private fun cancelPlaybackWatchdog() {
        playbackWatchdogJob?.cancel()
        playbackWatchdogJob = null
    }

    private fun escalateMedia3PlaybackFailure(alarm: Alarm) {
        cancelPlaybackWatchdog()
        val plan = AlarmAudioDirector.planMedia3Fallback(alarm)
        forceBuiltInSpeakerForFallback = plan.forceBuiltInSpeaker
        recordIncidentAsync(
            type = AlarmIncidentEvent.TYPE_AUDIO,
            status = AlarmIncidentEvent.STATUS_FAILED,
            reasonCode = "MEDIA3_FALLBACK_ROUTING_FORCED",
            source = "AlarmService"
        )
        startMedia3DefaultFallback(plan.fallbackAlarm)
    }

    private fun startMedia3DefaultFallback(alarm: Alarm) {
        cancelPlaybackWatchdog()
        recordIncidentAsync(
            type = AlarmIncidentEvent.TYPE_AUDIO,
            status = AlarmIncidentEvent.STATUS_REQUESTED,
            reasonCode = "MEDIA3_DEFAULT_FALLBACK_TO_LEGACY",
            source = "AlarmService"
        )
        startMediaPlayerAudioInternal(
            AlarmAudioDirector.planMedia3Fallback(alarm).fallbackAlarm
        )
    }

    @AndroidXOptIn(UnstableApi::class)
    private fun createMedia3Playback(
        mediaItem: MediaItem,
        audioAttributes: androidx.media3.common.AudioAttributes,
        repeatMode: Int,
        initialVolume: Float,
        onReady: () -> Unit,
        onEnded: () -> Unit,
        onError: (PlaybackException) -> Unit
    ): AlarmPlaybackPlayer {
        return callOnPlaybackMainThread {
            var readyReported = false
            val player = ExoPlayer.Builder(this)
                .setLooper(Looper.getMainLooper())
                .build()
                .apply {
                    setAudioAttributes(audioAttributes, false)
                    setMediaItem(mediaItem)
                    this.repeatMode = repeatMode
                    volume = initialVolume.coerceIn(0f, 1f)
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            when (playbackState) {
                                Player.STATE_READY -> {
                                    if (!readyReported) {
                                        readyReported = true
                                        onReady()
                                    }
                                }
                                Player.STATE_ENDED -> onEnded()
                                // Buffering and idle are transitions, not
                                // outcomes. The playback watchdog is what
                                // catches a ring that never leaves either.
                                Player.STATE_BUFFERING, Player.STATE_IDLE -> Unit
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            onError(error)
                        }
                    })
                    prepare()
                    playWhenReady = true
                }
            forcedSpeakerDevice()?.let { runCatching { player.setPreferredAudioDevice(it) } }
            Media3AlarmPlaybackPlayer(player)
        }
    }

    /**
     * The built-in speaker to force alarm output to when the user enabled
     * "use phone speakers", or null to keep default routing. Never overrides
     * system-managed hearing-aid / BLE devices.
     */
    private fun forcedSpeakerDevice(): android.media.AudioDeviceInfo? {
        val usePhoneSpeakers = forceBuiltInSpeakerForFallback ||
            preferencesManager.getCachedSettings().usePhoneSpeakers
        if (!usePhoneSpeakers) return null
        val audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return null
        val outputTypes = audioManager
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { it.type }
        if (!AlarmAudioRouting.shouldForceBuiltInSpeaker(usePhoneSpeakers, outputTypes)) {
            return null
        }
        return AlarmAudioRouting.builtInSpeaker(audioManager)
    }

    private fun releasePlaybackIfCurrent(playback: AlarmPlaybackPlayer) {
        try { playback.stopAndRelease() } catch (_: Exception) {}
        if (alarmPlayback === playback) {
            alarmPlayback = null
        }
    }

    private fun setConfiguredAlarmStreamVolume(alarm: Alarm) {
        streamVolume?.applyConfigured(alarm.volume)
    }

    private fun startMediaPlayerAudioInternal(alarm: Alarm) {
        // v1.2.0: Internet radio stream. Defensive: only accept http(s) URLs so a
        // malformed setting can't crash MediaPlayer with an unknown scheme.
        val radioUrl = alarm.internetRadioUrl.trim()
        // https only: cleartext is blocked at this targetSdk, so an http stream
        // would stall until the watchdog escalated instead of failing fast.
        if (radioUrl.startsWith("https://", ignoreCase = true)) {
            try {
                val player = MediaPlayer()
                val playback = MediaPlayerAlarmPlaybackPlayer(player)
                alarmPlayback = playback
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    forcedSpeakerDevice()?.let { runCatching { player.setPreferredDevice(it) } }
                }
                player.apply {
                    setAudioAttributes(AlarmAudioRouting.alarmMusicAttributes())
                    setDataSource(radioUrl)
                    isLooping = false  // Streams don't loop
                    setOnPreparedListener { mp ->
                        mp.start()
                        updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
                        recordIncidentAsync(
                            type = AlarmIncidentEvent.TYPE_AUDIO,
                            status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                            reasonCode = "INTERNET_RADIO_STARTED",
                            source = "AlarmService"
                        )
                        if (alarm.overrideSystemVolume) {
                            setConfiguredAlarmStreamVolume(alarm)
                        }
                        // v1.11.2: if a call landed during prepareAsync, honour it.
                        playbackRampGain = 1f
                        applyPlaybackGain()
                    }
                    // The stream failed (DNS, 404, codec mismatch), or it ended
                    // because the station hung up. Either way the alarm would go
                    // on without a sound, so play the default ringtone instead.
                    fun radioStopped(reasonCode: String) {
                        try { playback.stopAndRelease() } catch (_: Exception) {}
                        if (alarmPlayback === playback) alarmPlayback = null
                        recordIncidentAsync(
                            type = AlarmIncidentEvent.TYPE_AUDIO,
                            status = AlarmIncidentEvent.STATUS_FAILED,
                            reasonCode = reasonCode,
                            source = "AlarmService"
                        )
                        // On the service scope so the listener returns at once.
                        serviceScope.launch {
                            // Dismissed or snoozed in the meantime.
                            if (currentAlarmId == alarm.id) {
                                startAudio(alarm.copy(internetRadioUrl = ""))
                            }
                        }
                    }
                    setOnCompletionListener { radioStopped("INTERNET_RADIO_ENDED") }
                    setOnErrorListener { _, _, _ ->
                        radioStopped("INTERNET_RADIO_ERROR")
                        true
                    }
                    prepareAsync()
                }
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_REQUESTED,
                    reasonCode = "INTERNET_RADIO_PREPARING",
                    source = "AlarmService"
                )
                return  // Radio handles playback
            } catch (e: Exception) {
                // Fall through to default audio
                recordIncidentAsync(
                    type = AlarmIncidentEvent.TYPE_AUDIO,
                    status = AlarmIncidentEvent.STATUS_FAILED,
                    reasonCode = "INTERNET_RADIO_SETUP_FAILED_${e.javaClass.simpleName}",
                    source = "AlarmService"
                )
                try { alarmPlayback?.stopAndRelease() } catch (_: Exception) {}
                alarmPlayback = null
            }
        }

        val uri = firstChoiceTone(alarm)

        try {
            val fadeInMs = alarm.gradualVolumeSeconds * 1000L
            val player = MediaPlayer()
            val playback = MediaPlayerAlarmPlaybackPlayer(player)
            alarmPlayback = playback
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                forcedSpeakerDevice()?.let { runCatching { player.setPreferredDevice(it) } }
            }
            player.apply {
                setAudioAttributes(AlarmAudioRouting.alarmSonificationAttributes())
                setDataSource(applicationContext, uri)
                // v1.4.0: "Dismiss at ringtone end" — honour a song/ringtone's
                // natural length by disabling the loop and auto-dismissing
                // when playback completes.
                isLooping = !alarm.dismissAtRingtoneEnd
                if (alarm.dismissAtRingtoneEnd) {
                    setOnCompletionListener {
                        val id = currentAlarmId
                        if (id != -1L) {
                            val runIsTest = currentIsTest
                            serviceScope.launch { dismissAlarm(id, testRun = runIsTest) }
                        }
                    }
                }
                prepare()

                seekToRandomPoolOffset(alarm, playback)

                if (alarm.overrideSystemVolume) {
                    setConfiguredAlarmStreamVolume(alarm)
                }

                // For a fade-in we start at 0 so the first sample isn't the loud
                // attack of the ringtone; otherwise start at full so the user
                // hears the alarm immediately at the configured level.
                // A phone call turns either one down until it ends.
                playbackRampGain = if (fadeInMs > 0) 0f else 1f
                val initialGain = alarmPlaybackGain(
                    onCall = phoneCallActive,
                    challengeDuckingActive = challengeAudioDuckingActive,
                    challengeDuckPercent = challengeAudioDuckPercent,
                    rampGain = playbackRampGain
                )
                setVolume(initialGain, initialGain)
                start()
                updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
            }
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "MEDIA_PLAYER_STARTED",
                source = "AlarmService"
            )

            if (fadeInMs > 0) {
                // A Media3 tone that failed mid-fade leaves its fade running;
                // this one replaces it instead of racing it for the gain (#74).
                volumeJob?.cancel()
                volumeJob = serviceScope.launch {
                    val steps = 50
                    val stepDelay = fadeInMs / steps
                    for (i in 1..steps) {
                        delay(stepDelay)
                        // v1.11.2: the call observer takes priority; don't ramp
                        // volume during a call (it'll be restored on IDLE).
                        val volume = i.toFloat() / steps
                        playbackRampGain = volume
                        applyPlaybackGain()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start configured alarm sound; falling back to default tone", e)
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "MEDIA_PLAYER_FAILED_${e.javaClass.simpleName}",
                source = "AlarmService"
            )
            try { alarmPlayback?.stopAndRelease() } catch (_: Exception) {}
            alarmPlayback = null
            // The phone's default tone, then the one inside the app, skipping
            // whichever of them just failed. When every one fails the
            // notification, vibration and flashlight still fire.
            val bundled = AlarmToneFallback.bundledTone(packageName)
            AlarmToneFallback.playFirst(
                tones = AlarmToneFallback.fallbacks(uri, AlarmToneFallback.systemDefault(), bundled),
                bundled = bundled,
                start = { tone -> startFallbackTone(alarm, tone) },
                report = { succeeded, reasonCode ->
                    recordIncidentAsync(
                        type = AlarmIncidentEvent.TYPE_AUDIO,
                        status = if (succeeded) AlarmIncidentEvent.STATUS_SUCCEEDED else AlarmIncidentEvent.STATUS_FAILED,
                        reasonCode = reasonCode,
                        source = "AlarmService"
                    )
                }
            )
        }
    }

    /** The alarm's own tone, else the phone's default, else the tone inside the app. */
    private fun firstChoiceTone(alarm: Alarm): Uri {
        val bundled = AlarmToneFallback.bundledTone(packageName)
        val tone = AlarmToneFallback.firstChoice(alarm.ringtoneUri, AlarmToneFallback.systemDefault(), bundled)
        if (tone == bundled) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_REQUESTED,
                reasonCode = AlarmToneFallback.REASON_BUNDLED_FIRST,
                source = "AlarmService"
            )
        }
        return tone
    }

    /** Plays [tone] on a looping MediaPlayer, or releases it and throws. */
    private fun startFallbackTone(alarm: Alarm, tone: Uri) {
        val player = MediaPlayer()
        val playback = MediaPlayerAlarmPlaybackPlayer(player)
        alarmPlayback = playback
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                forcedSpeakerDevice()?.let { runCatching { player.setPreferredDevice(it) } }
            }
            player.apply {
                setAudioAttributes(AlarmAudioRouting.alarmSonificationAttributes())
                setDataSource(applicationContext, tone)
                isLooping = true
                prepare()
                // The configured sound failed before its own volume
                // was set, so the fallback tone sets it (#74).
                if (alarm.overrideSystemVolume) {
                    setConfiguredAlarmStreamVolume(alarm)
                }
                // v1.11.2: honour an active call right out of the gate.
                playbackRampGain = 1f
                val gain = alarmPlaybackGain(
                    onCall = phoneCallActive,
                    challengeDuckingActive = challengeAudioDuckingActive,
                    challengeDuckPercent = challengeAudioDuckPercent,
                    rampGain = playbackRampGain
                )
                setVolume(gain, gain)
                start()
                updateAlarmMediaSessionState(PlaybackState.STATE_PLAYING)
            }
        } catch (e: Exception) {
            runCatching { playback.stopAndRelease() }
            if (alarmPlayback === playback) alarmPlayback = null
            throw e
        }
    }

    private fun seekToRandomPoolOffset(alarm: Alarm, playback: AlarmPlaybackPlayer?) {
        if (alarm.ringtonePool.isBlank() || playback == null) return
        // Dismiss-at-ringtone-end auto-dismisses when the track finishes;
        // combined with a random start offset the guaranteed ring window
        // shrinks to the ~15 s seek tail — far too short to wake anyone.
        // A pool alarm with that mode always plays from the top.
        if (alarm.dismissAtRingtoneEnd) return
        val offset = randomRingtoneStartOffsetMs(
            durationMs = playback.durationMs(),
            randomUnit = kotlin.random.Random.nextDouble()
        )
        if (offset > 0L) {
            runCatching { playback.seekTo(offset) }
        }
    }

    /** False when this phone has no vibrator. */
    private fun startVibration(alarm: Alarm): Boolean {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        // Devices without a vibrator (some tablets, Wear shells, emulators) — skip silently.
        if (vibrator == null || vibrator?.hasVibrator() != true) return false

        if (Build.VERSION.SDK_INT >= 36 && startEscalatingEnvelope(alarm)) {
            return true
        }

        if (
            alarm.vibrationPattern != "escalating" &&
            AlarmHapticController.usesHapticOnlyProfile(alarm) &&
            startHapticOnlyCompositionLoop()
        ) {
            return true
        }

        val waveform = AlarmHapticController.waveform(alarm)

        val vibrationAttributes = alarmVibrationAttributes()
        if (vibrator?.hasAmplitudeControl() == true) {
            vibrator?.vibrate(
                VibrationEffect.createWaveform(waveform.pattern, waveform.amplitudes, 0),
                vibrationAttributes
            )
        } else {
            vibrator?.vibrate(VibrationEffect.createWaveform(waveform.pattern, 0), vibrationAttributes)
        }
        return true
    }

    @androidx.annotation.RequiresApi(36)
    private fun startEscalatingEnvelope(alarm: Alarm): Boolean {
        val activeVibrator = vibrator ?: return false
        val plan = AlarmHapticController.escalatingEnvelope(alarm) ?: return false
        return runCatching {
            if (!activeVibrator.areEnvelopeEffectsSupported()) return@runCatching false
            val builder = VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(plan.initialSharpness)
            plan.points.forEach { point ->
                builder.addControlPoint(point.intensity, point.sharpness, point.durationMillis)
            }
            val repeatingEffect = VibrationEffect.createRepeatingEffect(builder.build())
            activeVibrator.vibrate(
                repeatingEffect,
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
            )
            true
        }.getOrDefault(false)
    }

    private fun startHapticOnlyCompositionLoop(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val activeVibrator = vibrator ?: return false
        if (!activeVibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK
            )
        ) {
            return false
        }

        val vibrationAttributes = alarmVibrationAttributes()
        hapticOnlyJob?.cancel()
        hapticOnlyJob = serviceScope.launch {
            while (isActive) {
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.35f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.55f, 180)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.78f, 620)
                    .compose()
                activeVibrator.vibrate(effect, vibrationAttributes)
                delay(AlarmHapticController.HAPTIC_ONLY_COMPOSITION_INTERVAL_MS)
            }
        }
        return true
    }

    private fun alarmVibrationAttributes(): AudioAttributes {
        return AlarmAudioRouting.alarmSonificationAttributes()
    }

    private suspend fun snoozeAlarm(
        alarmId: Long,
        customMinutes: Int? = null,
        snoozeAtMillis: Long? = null,
        testRun: Boolean,
        userInitiated: Boolean = true
    ) {
        // A challenge-protected alarm must not be talked out of its challenge
        // by tapping Snooze past the cap, so check before anything is torn
        // down: the alarm has to keep ringing exactly as it was.
        val capped = repository.getById(alarmId)?.sanitized()
        val askedAt = System.currentTimeMillis()
        val cutoffAt = capped?.let { snoozeCutoffAt(it, currentScheduledAt, testRun) }
        val pastCutoff = SnoozeCutoff.reached(cutoffAt, askedAt)
        if (capped != null &&
            SnoozeCapPolicy.outcomeFor(capped, currentSnoozeCount, pastCutoff) == SnoozeCapOutcome.REFUSE
        ) {
            recordIncident(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = snoozeRefusalReason(capped, pastCutoff),
                source = "AlarmService",
                alarmId = capped.id,
                testRun = testRun
            )
            // Still ringing: put back the snapshot the ringing screen released.
            if (currentAlarmId != -1L) {
                activeAlarm.set(ActiveAlarmSnapshot(currentAlarmId, currentScheduledAt, currentFireId, currentIsTest))
            }
            refreshFiringNotification(capped)
            return
        }
        if (!testRun) SnoozeCountdownReceiver.cancel(this)
        autoSilenceJob?.cancel()
        backupSoundJob?.cancel()
        flashlightJob?.cancel()
        volumeJob?.cancel()
        stopAlarmPlayback()
        // Not ringing any more. A snooze used to leave this set, so opening the
        // app showed the ringing screen for a snoozed alarm and Test now said an
        // alarm was ringing until the app was restarted.
        if (!testRun) AlarmRuntimeState.clearActiveRing(this, expectedAlarmId = alarmId)
        activeAlarm.set(null)
        val alarm = repository.getById(alarmId)?.sanitized()
        if (alarm != null) {
            val webhookScheduledAt = currentScheduledAt
            val webhookFireId = currentFireId
            // Snoozing manually means the user interacted with the alarm, so cancel
            // any pending Guardian Angel call/SMS — they're plainly awake enough to
            // hit snooze. An unanswered auto-snooze leaves Guardian armed. An
            // alarm without a contact can hold the wait of one it took over from.
            if (!testRun && userInitiated) GuardianCountdown.cancel(applicationContext, alarm.id)
            if (!testRun) {
                val rounds = if (userInitiated) 0 else AlarmRuntimeState.unansweredRounds(this, alarm.id) + 1
                AlarmRuntimeState.setUnansweredRounds(this, alarm.id, rounds)
            }
            val nextSnoozeCount = currentSnoozeCount + 1
            // v1.6.3: Track which event was actually persisted so the webhook
            // emits the matching event name. The previous code recorded
            // ACTION_DISMISSED when the snooze cap was hit but still fired the
            // "snoozed" webhook — Tasker integrations got the wrong event.
            val webhookEvent: WebhookEvent
            if (SnoozeCapPolicy.outcomeFor(alarm, currentSnoozeCount, pastCutoff) ==
                SnoozeCapOutcome.AUTO_DISMISS
            ) {
                // Max snoozes or the cutoff reached - treat as dismiss
                if (SnoozeCapPolicy.snoozesRemaining(alarm, currentSnoozeCount) == 0) {
                    currentSnoozeCount = alarm.maxSnoozeCount
                }
                recordEvent(alarm, AlarmEvent.ACTION_DISMISSED, testRun = testRun)
                recordIncident(
                    type = AlarmIncidentEvent.TYPE_USER_ACTION,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = AlarmIncidentEvent.REASON_MAX_SNOOZE_DISMISSED,
                    source = "AlarmService",
                    alarmId = alarm.id,
                    testRun = testRun
                )
                // A user who snoozed to the cap is the strongest still-asleep
                // signal there is — the cap-exhaustion auto-dismiss must not
                // skip the wake-confirmation follow-up a real dismiss gets.
                if (AlarmPostDismissController.shouldScheduleWakeConfirmation(alarm)) {
                    scheduleWakeConfirmation(
                        alarm = alarm,
                        fireId = currentFireId,
                        scheduledAt = currentScheduledAt,
                        testRun = testRun
                    )
                }
                clearAlarmRuntimeState(alarmId, testRun)
                currentSnoozeCount = 0
                currentAlarmId = -1
                activeAlarm.set(null)
                outcomes.finishOccurrence(testRun, alarmId, currentScheduledAt, currentWakeConfirmRefireCount > 0)
                if (!testRun && AlarmPostDismissController.shouldAutoDeleteAfterDismiss(alarm)) {
                    alarmScheduler.cancel(alarm.id)
                    repository.delete(alarm)
                }
                webhookEvent = WebhookEvent.AlarmDismissed
            } else {
                if (!testRun) {
                    AlarmRuntimeState.rememberOccurrence(this, alarmId, currentScheduledAt)
                    alarmScheduler.holdNextArmForSnooze(alarm, currentScheduledAt, currentWakeConfirmRefireCount > 0)
                }
                currentSnoozeCount = nextSnoozeCount
                persistSnoozeCount(alarmId, currentSnoozeCount, testRun)
                val snoozeStartedAt = System.currentTimeMillis()
                val snoozeEndAt = SnoozeCutoff.snoozeEnd(
                    alarm = alarm,
                    snoozeNumber = currentSnoozeCount,
                    now = snoozeStartedAt,
                    cutoffAt = cutoffAt,
                    customMinutes = customMinutes,
                    untilMillis = snoozeAtMillis
                )
                val snoozeArmed = outcomes.scheduleSnooze(testRun, alarm, snoozeEndAt) { _, atMillis ->
                    AlarmTestRun.scheduleSnooze(
                        context = this@AlarmService,
                        alarmId = alarm.id,
                        scheduledAt = webhookScheduledAt,
                        fireId = webhookFireId,
                        atMillis = atMillis
                    )
                }
                if (snoozeArmed && !testRun) {
                    SnoozeCountdownReceiver.schedule(
                        context = this@AlarmService,
                        startAtMillis = snoozeStartedAt,
                        endAtMillis = snoozeEndAt,
                        alarmId = alarm.id,
                        is24Hour = preferencesManager.getCachedSettings().is24HourFormat
                    )
                }
                recordEvent(alarm, AlarmEvent.ACTION_SNOOZED, testRun = testRun)
                recordIncident(
                    type = AlarmIncidentEvent.TYPE_USER_ACTION,
                    status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                    reasonCode = "SNOOZED",
                    source = "AlarmService",
                    alarmId = alarm.id,
                    testRun = testRun
                )
                webhookEvent = WebhookEvent.AlarmSnoozed
            }
            outcomes.fireWebhook(
                testRun = testRun,
                event = webhookEvent,
                alarm = alarm,
                timeFormatted = wireAlarmTime(alarm),
                scheduledForMillis = webhookScheduledAt.takeIf { it > 0L },
                fireId = webhookFireId
            )
            outcomes.publishIdle(testRun, alarm.id)
        } else {
            recordIncident(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "SNOOZE_ALARM_ROW_MISSING",
                source = "AlarmService",
                alarmId = alarmId,
                testRun = testRun
            )
            clearAlarmRuntimeState(alarmId, testRun)
            currentSnoozeCount = 0
            currentAlarmId = -1
            activeAlarm.set(null)
        }
        leaveForeground()
        stopSelf()
    }

    private fun snoozeRefusalReason(alarm: Alarm, pastCutoff: Boolean): String = when {
        !alarm.snoozeEnabled -> "SNOOZE_DISABLED"
        pastCutoff -> "SNOOZE_CUTOFF_REACHED"
        else -> "SNOOZE_CAP_REACHED"
    }

    private suspend fun dismissAlarm(
        alarmId: Long,
        challengeRetryCount: Int = 0,
        challengeSolveTimeMs: Long = 0L,
        testRun: Boolean
    ) {
        if (!testRun) SnoozeCountdownReceiver.cancel(this)
        autoSilenceJob?.cancel()
        backupSoundJob?.cancel()
        flashlightJob?.cancel()
        volumeJob?.cancel()
        stopAlarmPlayback()
        val alarm = repository.getById(alarmId)?.sanitized()
        if (alarm != null) {
            val wakeConfirmFireId = currentFireId.ifBlank {
                AlarmIncidentEvent.fireIdFor(alarm.id, currentScheduledAt)
            }
            val wakeConfirmScheduledAt = currentScheduledAt
            recordEvent(
                alarm = alarm,
                action = AlarmEvent.ACTION_DISMISSED,
                challengeRetryCount = challengeRetryCount,
                challengeSolveTimeMs = challengeSolveTimeMs,
                testRun = testRun
            )
            recordIncident(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = AlarmIncidentEvent.REASON_DISMISSED,
                source = "AlarmService",
                alarmId = alarm.id,
                testRun = testRun
            )
            clearAlarmRuntimeState(alarmId, testRun)
            currentSnoozeCount = 0
            currentAlarmId = -1
            activeAlarm.set(null)

            // F8: Webhook on dismiss (fire-and-forget on its own scope)
            outcomes.fireWebhook(
                testRun = testRun,
                event = WebhookEvent.AlarmDismissed,
                alarm = alarm,
                timeFormatted = wireAlarmTime(alarm),
                scheduledForMillis = wakeConfirmScheduledAt.takeIf { it > 0L },
                fireId = wakeConfirmFireId
            )

            // v1.15.1: Per-alarm dismiss action (AlarmKit pattern)
            outcomes.runDismissAction(testRun, alarm)

            // F11: TTS morning announcement
            if (AlarmPostDismissController.shouldSpeakMorningAnnouncement(alarm)) {
                speakMorningAnnouncement()
            }

            // F12: Morning briefing screen
            showMorningBriefing(alarm)

            // F5: Post-alarm wake confirmation
            if (AlarmPostDismissController.shouldScheduleWakeConfirmation(alarm)) {
                scheduleWakeConfirmation(
                    alarm = alarm,
                    fireId = wakeConfirmFireId,
                    scheduledAt = wakeConfirmScheduledAt,
                    testRun = testRun
                )
            }

            // v1.2.0: Cancel guardian if active (alarm was dismissed in time).
            // A test never armed one, and a real one may be waiting.
            if (!testRun) GuardianCountdown.cancel(applicationContext, alarm.id)
        } else {
            recordIncident(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "DISMISS_ALARM_ROW_MISSING",
                source = "AlarmService",
                alarmId = alarmId,
                testRun = testRun
            )
            clearAlarmRuntimeState(alarmId, testRun)
            currentSnoozeCount = 0
            currentAlarmId = -1
            activeAlarm.set(null)
        }
        outcomes.finishOccurrence(testRun, alarmId, currentScheduledAt, currentWakeConfirmRefireCount > 0)
        if (!testRun && alarm != null && AlarmPostDismissController.shouldAutoDeleteAfterDismiss(alarm)) {
            alarmScheduler.cancel(alarm.id)
            repository.delete(alarm)
        }
        outcomes.publishIdle(testRun, alarmId)
        leaveForeground()
        stopSelf()
    }

    /**
     * Ends [alarmId]'s own occurrence while a different alarm rings: its
     * fallback screen or card was still up when the other ring took over, or
     * its snooze was ended early (#84). Its rows carry its own time, and the
     * ring on screen keeps its sound, state and service. The morning
     * announcement and briefing wait for the ring that is still going.
     */
    private suspend fun dismissOtherAlarm(
        alarmId: Long,
        scheduledAt: Long,
        fireId: String,
        challengeRetryCount: Int,
        challengeSolveTimeMs: Long,
        earlyDismiss: Boolean
    ) {
        SnoozeCountdownReceiver.cancelFor(
            this,
            alarmId,
            snoozedHere = AlarmRuntimeState.snoozeCount(this, alarmId) > 0
        )
        val now = System.currentTimeMillis()
        val alarm = repository.getById(alarmId)?.sanitized()
        if (alarm == null) {
            recordIncident(
                type = AlarmIncidentEvent.TYPE_USER_ACTION,
                status = AlarmIncidentEvent.STATUS_FAILED,
                reasonCode = "DISMISS_ALARM_ROW_MISSING",
                source = "AlarmService",
                alarmId = alarmId,
                fireId = fireId,
                scheduledAt = scheduledAt,
                testRun = false
            )
            AlarmRuntimeState.clear(this, alarmId)
            return
        }
        outcomes.recordEvent(false) {
            AlarmFireDismissContract.alarmEvent(
                alarm = alarm,
                scheduledAt = AlarmRuntimeState.occurrenceTime(this, alarmId, scheduledAt),
                firedAt = RingActionRouting.firedAtForAction(scheduledAt, now, earlyDismiss, challengeSolveTimeMs),
                action = AlarmEvent.ACTION_DISMISSED,
                actionAt = now,
                challengeRetryCount = challengeRetryCount,
                challengeSolveTimeMs = challengeSolveTimeMs,
                snoozeCount = AlarmRuntimeState.snoozeCount(this, alarmId)
            )
        }
        recordIncident(
            type = AlarmIncidentEvent.TYPE_USER_ACTION,
            status = AlarmIncidentEvent.STATUS_SUCCEEDED,
            reasonCode = AlarmIncidentEvent.REASON_DISMISSED,
            source = "AlarmService",
            alarmId = alarm.id,
            fireId = fireId,
            scheduledAt = scheduledAt,
            testRun = false
        )
        AlarmRuntimeState.clear(this, alarmId)
        outcomes.fireWebhook(
            testRun = false,
            event = WebhookEvent.AlarmDismissed,
            alarm = alarm,
            timeFormatted = wireAlarmTime(alarm),
            scheduledForMillis = scheduledAt.takeIf { it > 0L },
            fireId = fireId
        )
        outcomes.runDismissAction(false, alarm)
        if (AlarmPostDismissController.shouldScheduleWakeConfirmation(alarm)) {
            scheduleWakeConfirmation(
                alarm = alarm,
                fireId = fireId,
                scheduledAt = scheduledAt,
                refireCount = 0,
                testRun = false
            )
        }
        GuardianCountdown.cancel(applicationContext, alarm.id)
        outcomes.finishOccurrence(false, alarmId, scheduledAt)
        if (AlarmPostDismissController.shouldAutoDeleteAfterDismiss(alarm)) {
            alarmScheduler.cancel(alarm.id)
            repository.delete(alarm)
        }
    }

    /**
     * Snoozes [alarmId]'s own occurrence while a different alarm rings, the
     * way [dismissOtherAlarm] ends one. Its count is its own, and so are the
     * cap, the progressive length and the countdown.
     */
    private suspend fun snoozeOtherAlarm(
        alarmId: Long,
        scheduledAt: Long,
        fireId: String,
        customMinutes: Int?,
        snoozeAtMillis: Long?
    ) {
        val alarm = repository.getById(alarmId)?.sanitized() ?: return
        val count = AlarmRuntimeState.snoozeCount(this, alarmId)
        val cutoffAt = snoozeCutoffAt(alarm, scheduledAt, testRun = false)
        val pastCutoff = SnoozeCutoff.reached(cutoffAt, System.currentTimeMillis())
        when (SnoozeCapPolicy.outcomeFor(alarm, count, pastCutoff)) {
            SnoozeCapOutcome.REFUSE -> {
                recordIncident(
                    type = AlarmIncidentEvent.TYPE_USER_ACTION,
                    status = AlarmIncidentEvent.STATUS_SKIPPED,
                    reasonCode = snoozeRefusalReason(alarm, pastCutoff),
                    source = "AlarmService",
                    alarmId = alarm.id,
                    fireId = fireId,
                    scheduledAt = scheduledAt,
                    testRun = false
                )
                return
            }
            SnoozeCapOutcome.AUTO_DISMISS -> {
                dismissOtherAlarm(alarmId, scheduledAt, fireId, 0, 0L, earlyDismiss = false)
                return
            }
            else -> Unit
        }
        val nextCount = count + 1
        AlarmRuntimeState.rememberOccurrence(this, alarmId, scheduledAt)
        alarmScheduler.holdNextArmForSnooze(alarm, scheduledAt, wakeCheckRefire = false)
        AlarmRuntimeState.setSnoozeCount(this, alarmId, nextCount)
        AlarmRuntimeState.setUnansweredRounds(this, alarmId, 0)
        val startedAt = System.currentTimeMillis()
        val endAt = SnoozeCutoff.snoozeEnd(alarm, nextCount, startedAt, cutoffAt, customMinutes, snoozeAtMillis)
        if (outcomes.scheduleSnooze(false, alarm, endAt) { _, _ -> false }) {
            SnoozeCountdownReceiver.schedule(
                context = this,
                startAtMillis = startedAt,
                endAtMillis = endAt,
                alarmId = alarm.id,
                is24Hour = preferencesManager.getCachedSettings().is24HourFormat
            )
        }
        outcomes.recordEvent(false) {
            AlarmFireDismissContract.alarmEvent(
                alarm = alarm,
                scheduledAt = AlarmRuntimeState.occurrenceTime(this, alarmId, scheduledAt),
                firedAt = RingActionRouting.firedAtForAction(scheduledAt, startedAt, false, 0L),
                action = AlarmEvent.ACTION_SNOOZED,
                actionAt = startedAt,
                challengeRetryCount = 0,
                challengeSolveTimeMs = 0L,
                snoozeCount = nextCount
            )
        }
        recordIncident(
            type = AlarmIncidentEvent.TYPE_USER_ACTION,
            status = AlarmIncidentEvent.STATUS_SUCCEEDED,
            reasonCode = "SNOOZED",
            source = "AlarmService",
            alarmId = alarm.id,
            fireId = fireId,
            scheduledAt = scheduledAt,
            testRun = false
        )
        GuardianCountdown.cancel(applicationContext, alarm.id)
        outcomes.fireWebhook(
            testRun = false,
            event = WebhookEvent.AlarmSnoozed,
            alarm = alarm,
            timeFormatted = wireAlarmTime(alarm),
            scheduledForMillis = scheduledAt.takeIf { it > 0L },
            fireId = fireId
        )
    }

    /**
     * Stops a test ring outright, from the screen or the notification. Nothing
     * is recorded and nothing is scheduled: a test never fired a real
     * occurrence, so there is nothing to finish.
     */
    private fun endTestRun() {
        autoSilenceJob?.cancel()
        backupSoundJob?.cancel()
        flashlightJob?.cancel()
        volumeJob?.cancel()
        stopAlarmPlayback()
        AlarmTestRun.clearSnoozeCount(this)
        currentSnoozeCount = 0
        currentAlarmId = -1
        activeAlarm.set(null)
        leaveForeground()
        stopSelf()
    }

    // F11: TTS morning announcement. The speaking and the engine cleanup live
    // in [MorningAnnouncement], which outlives this service: dismiss stops the
    // service right away, and the forecast may still be on its way.
    private fun speakMorningAnnouncement() {
        // The spoken clock stays 12-hour whatever the display setting says:
        // a text-to-speech engine reads "seven oh five" naturally and
        // "oh seven hundred" badly.
        val now = java.time.LocalTime.now()
        val language = MorningAnnouncement.language(this)
        val text = AlarmPostDismissController.morningAnnouncementText(
            template = getString(R.string.briefing_spoken_time_and_date),
            spokenTime = AlarmTimeFormatter.format(now.hour, now.minute, is24Hour = false, locale = language),
            now = now,
            locale = language
        )

        // #73: the announcement speaks the weather too. A forecast an hour old
        // or newer is used as is. Otherwise one is fetched, with the wait
        // capped so the announcement never hangs on the network. No weather
        // setting or no location (manual or detected) means no weather.
        val app = applicationContext
        val query = WeatherRepository.queryFor(preferencesManager.getCachedSettings())
        val weather: (suspend () -> String?)? = query?.let { q ->
            {
                weatherRepository.freshForAlarm(q, MorningAnnouncement.WEATHER_WAIT_MILLIS)?.let { response ->
                    AlarmPostDismissController.spokenWeatherText(
                        weather = response,
                        nowTemplate = app.getString(R.string.briefing_spoken_weather_now),
                        highLowTemplate = app.getString(R.string.briefing_spoken_high_low)
                    ) { code -> app.getString(WeatherCodes.describeRes(code)) }
                }
            }
        }
        MorningAnnouncement.announce(app, text, weather)
    }

    // F12: Launch morning briefing Activity
    private fun showMorningBriefing(alarm: Alarm) {
        val settings = preferencesManager.getCachedSettings()
        if (!AlarmPostDismissController.shouldShowMorningBriefing(settings)) return

        val hasLocation = settings.lastKnownLatitude != 0.0 || settings.lastKnownLongitude != 0.0
        val cachedWeather = if (settings.showWeatherOnDashboard) {
            weatherRepository.getCachedWeather(
                latitude = settings.lastKnownLatitude.takeIf { hasLocation },
                longitude = settings.lastKnownLongitude.takeIf { hasLocation }
            )
        } else {
            null
        }
        val events = if (settings.showCalendarOnDashboard) {
            calendarRepository.getTodayEvents().getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val payload = AlarmPostDismissController.morningBriefingPayload(
            alarm = alarm,
            is24Hour = preferencesManager.getCachedSettings().is24HourFormat,
            weather = AlarmPostDismissController.cachedWeatherSummary(
                weather = cachedWeather,
                highLowTemplate = getString(R.string.briefing_weather_high_low),
                precipTemplate = getString(R.string.briefing_weather_precip),
                describeCode = { code -> getString(WeatherCodes.describeRes(code)) }
            ),
            nextEvent = AlarmPostDismissController.nextCalendarEventSummary(
                events = events,
                untitledLabel = getString(R.string.briefing_calendar_event),
                allDayTemplate = getString(R.string.briefing_calendar_all_day),
                atTemplate = getString(R.string.briefing_calendar_at),
                is24Hour = preferencesManager.getCachedSettings().is24HourFormat
            )
        )

        val intent = Intent(this, MorningBriefingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MorningBriefingActivity.EXTRA_TIME, payload.time)
            putExtra(MorningBriefingActivity.EXTRA_DATE, payload.date)
            putExtra(MorningBriefingActivity.EXTRA_WEATHER, payload.weather)  // Weather cached separately
            putExtra(MorningBriefingActivity.EXTRA_NEXT_EVENT, payload.nextEvent)
            putExtra(MorningBriefingActivity.EXTRA_ROUTINE, payload.routine)
        }
        runCatching { startActivity(intent) }
            .onFailure { Log.w(TAG, "Post-dismiss summary could not be shown", it) }
    }

    // F5: Schedule wake confirmation via exact AlarmManager. Clamp the
    // configured delay to a sane minimum so a value of 0 (or a negative one
    // resulting from a corrupt setting) doesn't fire the prompt the same
    // instant we dismissed.
    private fun scheduleWakeConfirmation(
        alarm: Alarm,
        fireId: String,
        scheduledAt: Long,
        refireCount: Int = currentWakeConfirmRefireCount,
        testRun: Boolean = currentIsTest
    ) {
        WakeConfirmReceiver.schedule(
            context = applicationContext,
            alarm = alarm,
            fireId = fireId,
            scheduledAt = scheduledAt,
            refireCount = refireCount,
            testRun = testRun
        )
        recordIncidentAsync(
            type = AlarmIncidentEvent.TYPE_WAKE_CONFIRM,
            status = AlarmIncidentEvent.STATUS_REQUESTED,
            reasonCode = "WAKE_CONFIRM_SCHEDULED",
            source = "AlarmService",
            alarmId = alarm.id,
            fireId = fireId,
            scheduledAt = scheduledAt,
            testRun = testRun
        )
    }

    /**
     * The time as this phone shows it, for a notification a person reads.
     *
     * Follows the device locale, so a Japanese phone gets the Japanese
     * meridiem and the ringing notification matches the alarm card that
     * launched it. Deliberately not the same function as [wireAlarmTime].
     * A ring moved with "Change only the next ring" goes by its own time.
     */
    private fun displayAlarmTime(alarm: Alarm): String {
        val firstRingAt = AlarmRuntimeState.occurrenceTime(this, alarm.id, currentScheduledAt)
        val time = OneOffRing.of(alarm)?.takeIf { it.millis(alarm) == firstRingAt }?.at?.toLocalTime()
            ?: alarm.time
        return AlarmTimeFormatter.format(
            time.hour,
            time.minute,
            preferencesManager.getCachedSettings().is24HourFormat
        )
    }

    /**
     * The time as it goes out over a webhook payload or a broadcast extra.
     *
     * Pinned to Locale.US on purpose: this is a value another system parses or
     * matches on, and it must not change shape when the phone's language does.
     * Anything a person reads should call [displayAlarmTime] instead.
     */
    private fun wireAlarmTime(alarm: Alarm): String {
        val time = alarm.time
        return if (preferencesManager.getCachedSettings().is24HourFormat) {
            String.format(Locale.US, "%02d:%02d", time.hour, time.minute)
        } else {
            val h = if (time.hour % 12 == 0) 12 else time.hour % 12
            val amPm = if (time.hour < 12) "AM" else "PM"
            String.format(Locale.US, "%d:%02d %s", h, time.minute, amPm)
        }
    }

    private suspend fun handOverGuardian(fromAlarmId: Long, toAlarmId: Long?) {
        try {
            GuardianCountdown.handOver(
                context = applicationContext,
                fromAlarmId = fromAlarmId,
                toAlarmId = toAlarmId,
                alarmById = repository::getById,
                stillRinging = { AlarmRuntimeState.readActiveRing(this)?.alarmId == toAlarmId }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to pass on the emergency contact alert of alarm $fromAlarmId", e)
        }
    }

    /**
     * Completes the lifecycle of an alarm that was still ringing when a
     * different alarm's ACTION_START_ALARM preempted it: records the missed
     * outcome with the *preempted* fire's identifiers (the service fields
     * already hold the new alarm's) and re-arms the next occurrence.
     */
    private suspend fun finalizePreemptedAlarm(
        alarmId: Long,
        scheduledAt: Long,
        firedAt: Long,
        snoozeCount: Int,
        fireId: String,
        wakeCheckRefire: Boolean
    ) {
        try {
            val alarm = repository.getById(alarmId)
            if (alarm != null) {
                eventRepository.record(
                    AlarmFireDismissContract.alarmEvent(
                        alarm = alarm,
                        scheduledAt = AlarmRuntimeState.occurrenceTime(this, alarmId, scheduledAt),
                        firedAt = firedAt,
                        action = AlarmEvent.ACTION_MISSED,
                        actionAt = System.currentTimeMillis(),
                        challengeRetryCount = 0,
                        challengeSolveTimeMs = 0L,
                        snoozeCount = snoozeCount
                    )
                )
            }
            alarmIncidentRepository.recordAsync(
                alarmId = alarmId,
                fireId = fireId.ifBlank { AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt) },
                scheduledAt = scheduledAt,
                type = AlarmIncidentEvent.TYPE_FOREGROUND_SERVICE,
                status = AlarmIncidentEvent.STATUS_SUCCEEDED,
                reasonCode = "PREEMPTED_BY_OVERLAPPING_ALARM",
                source = "AlarmService"
            )
            clearAlarmRuntimeState(alarmId)
            alarmScheduler.handleAlarmFired(alarmId, scheduledAt, wakeCheckRefire)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to finalize preempted alarm $alarmId", e)
        }
    }

    private suspend fun recordEvent(
        alarm: Alarm,
        action: String,
        challengeRetryCount: Int = 0,
        challengeSolveTimeMs: Long = 0L,
        testRun: Boolean = currentIsTest
    ) {
        outcomes.recordEvent(testRun) {
            AlarmFireDismissContract.alarmEvent(
                alarm = alarm,
                // A snoozed ring's rows go at its first ring, not the last snooze.
                scheduledAt = if (testRun) {
                    currentScheduledAt
                } else {
                    AlarmRuntimeState.occurrenceTime(this, alarm.id, currentScheduledAt)
                },
                firedAt = alarmFiredAt,
                action = action,
                actionAt = System.currentTimeMillis(),
                challengeRetryCount = challengeRetryCount,
                challengeSolveTimeMs = challengeSolveTimeMs,
                snoozeCount = currentSnoozeCount
            )
        }
    }

    private fun recordIncidentAsync(
        type: String,
        status: String,
        reasonCode: String,
        source: String,
        alarmId: Long = currentAlarmId,
        fireId: String = currentFireId,
        scheduledAt: Long = currentScheduledAt,
        testRun: Boolean = currentIsTest
    ) {
        // Repository-owned scope: records issued right before stopSelf()
        // must not race serviceScope.cancel() in onDestroy().
        outcomes.recordIncidentAsync(
            testRun = testRun,
            alarmId = alarmId,
            fireId = fireId.ifBlank { AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt) },
            scheduledAt = scheduledAt,
            type = type,
            status = status,
            reasonCode = reasonCode,
            source = source
        )
    }

    private suspend fun recordIncident(
        type: String,
        status: String,
        reasonCode: String,
        source: String,
        alarmId: Long = currentAlarmId,
        fireId: String = currentFireId,
        scheduledAt: Long = currentScheduledAt,
        testRun: Boolean = currentIsTest
    ) {
        outcomes.recordIncident(
            testRun = testRun,
            alarmId = alarmId,
            fireId = fireId.ifBlank { AlarmIncidentEvent.fireIdFor(alarmId, scheduledAt) },
            scheduledAt = scheduledAt,
            type = type,
            status = status,
            reasonCode = reasonCode,
            source = source
        )
    }

    // A test keeps its own snooze count, so testing an alarm never spends or
    // resets the snoozes of a real ring of the same alarm.
    private fun readPersistedSnoozeCount(alarmId: Long, testRun: Boolean): Int =
        if (testRun) AlarmTestRun.snoozeCount(this, alarmId) else AlarmRuntimeState.snoozeCount(this, alarmId)

    private fun persistSnoozeCount(alarmId: Long, count: Int, testRun: Boolean) =
        if (testRun) {
            AlarmTestRun.setSnoozeCount(this, alarmId, count)
        } else {
            AlarmRuntimeState.setSnoozeCount(this, alarmId, count)
        }

    private fun clearAlarmRuntimeState(alarmId: Long, testRun: Boolean = false) =
        if (testRun) AlarmTestRun.clearSnoozeCount(this) else AlarmRuntimeState.clear(this, alarmId)

    private fun showMissedNotification(alarm: Alarm, autoSilenceMinutes: Long = DEFAULT_AUTO_SILENCE_MINUTES) {
        val nm = getSystemService(NotificationManager::class.java)
        val timeStr = displayAlarmTime(alarm)
        val label = AlarmPublicText.requiredAlarmLabel(
            context = this,
            label = alarm.label,
            hideLabel = preferencesManager.getCachedSettings().hideAlarmLabelsOnPublicSurfaces
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(
                AlarmNotificationSemantics.styled(
                    text = getString(R.string.notif_missed_title),
                    urgency = AlarmNotificationSemantics.Urgency.DANGER
                )
            )
            .setContentText(
                resources.getQuantityString(
                    R.plurals.notif_missed_auto_silenced,
                    autoSilenceMinutes.toInt(),
                    label,
                    timeStr,
                    autoSilenceMinutes
                )
            )
            .setContentIntent(AlarmHelpLink.pendingIntent(this))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .build()
        nm.notify(MISSED_NOTIFICATION_ID, notification)
    }

    private fun startFlashlightStrobe(plan: AlarmFlashlightStrobePlan) {
        try {
            val cameraManager = getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull() ?: return
            flashlightJob = serviceScope.launch {
                try {
                    while (isActive) {
                        try {
                            cameraManager.setTorchMode(cameraId, true)
                            delay(plan.onMillis)
                            cameraManager.setTorchMode(cameraId, false)
                            delay(plan.offMillis)
                        } catch (_: Exception) {
                            // Sensor access revoked mid-strobe (rare but possible
                            // when the user opens the Camera app during an alarm).
                            break
                        }
                    }
                } finally {
                    // v1.5.1: Always ensure the torch ends up OFF, even if the
                    // loop broke after a successful "on" call.
                    try { cameraManager.setTorchMode(cameraId, false) } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
    }

    private fun stopAlarmPlayback() {
        OnCallDndOverride.end(this)
        soundDelayJob?.cancel()
        soundDelayJob = null
        AlarmSoundDelay.end()
        volumeJob?.cancel()
        volumeJob = null
        playbackWatchdogJob?.cancel()
        playbackWatchdogJob = null
        spotifyLaunchJob?.cancel()
        spotifyLaunchJob = null
        firingScreenCheckJob?.cancel()
        firingScreenCheckJob = null
        hapticOnlyJob?.cancel()
        hapticOnlyJob = null
        releaseAlarmMediaSession()
        // A ring preempted by another alarm comes through here without the
        // service scope being cancelled, so its pending escalation has to
        // stop here or it would raise the next ring's volume.
        backupSoundJob?.cancel()
        backupSoundJob = null
        volumeLockJob?.cancel()
        volumeLockJob = null
        nameSpeaker.stop()
        coverDisplay.stop()
        restoreBackupSoundVolume()
        flashlightJob?.cancel()
        flashlightJob = null
        snoozeCutoffJob?.cancel()
        snoozeCutoffJob = null
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            cm.cameraIdList.firstOrNull()?.let { cm.setTorchMode(it, false) }
        } catch (_: Exception) {}
        try {
            alarmPlayback?.stopAndRelease()
        } catch (_: Exception) { /* already released */ }
        alarmPlayback = null
        vibrator?.cancel()
        vibrator = null
        abandonAlarmAudioFocus()
        unregisterCallObserver()
        phoneCallActive = false
        forceBuiltInSpeakerForFallback = false
        challengeAudioDuckingActive = false
        challengeAudioDuckPercent = 35
        playbackRampGain = 1f
    }

    private fun requestAlarmAudioFocus() {
        val result = audioFocus?.request() ?: return
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            recordIncidentAsync(
                type = AlarmIncidentEvent.TYPE_AUDIO,
                status = AlarmIncidentEvent.STATUS_SKIPPED,
                reasonCode = "AUDIO_FOCUS_DENIED_$result",
                source = "AlarmService"
            )
        }
    }

    private fun abandonAlarmAudioFocus() {
        audioFocus?.abandon()
    }

    /**
     * Watches for incoming or in-progress calls so the alarm plays quietly
     * under them instead of over them.
     *
     * On API 31+ uses [AudioManager.addOnModeChangedListener] which requires
     * zero runtime permissions (unlike `TelephonyManager.registerTelephonyCallback`
     * which requires `READ_PHONE_STATE` on Android 12+). Falls back to
     * `PhoneStateListener` on API 26-30.
     */
    private fun registerCallObserver() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                if (audioModeChangedListener != null) return
                val listener = AudioManager.OnModeChangedListener { mode ->
                    applyPhoneCall(isCallAudioMode(mode))
                }
                audioModeChangedListener = listener
                audioManager.addOnModeChangedListener(mainExecutor, listener)
                applyPhoneCall(isCallAudioMode(audioManager.mode))
            } else {
                val telephony = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
                @Suppress("DEPRECATION")
                if (legacyPhoneStateListener != null) return
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Pre-API-31 fallback")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        applyCallState(state)
                    }
                }
                @Suppress("DEPRECATION")
                legacyPhoneStateListener = listener
                @Suppress("DEPRECATION")
                telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Call-state observer registration failed; alarm will play at full volume during calls", e)
            audioModeChangedListener = null
            legacyPhoneStateListener = null
        }
    }

    private fun unregisterCallObserver() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioModeChangedListener?.let { listener ->
                runCatching { audioManager?.removeOnModeChangedListener(listener) }
            }
            audioModeChangedListener = null
        } else {
            val telephony = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            @Suppress("DEPRECATION")
            legacyPhoneStateListener?.let { listener ->
                try {
                    @Suppress("DEPRECATION")
                    telephony?.listen(listener, PhoneStateListener.LISTEN_NONE)
                } catch (_: Exception) {}
            }
            @Suppress("DEPRECATION")
            legacyPhoneStateListener = null
        }
    }

    /**
     * Volume side-effect for a call-state change. Uses player-local volume
     * (per-player attenuation, 0..1) rather than touching the system
     * STREAM_ALARM volume so we don't fight the gradual-volume coroutine or
     * surprise the user post-call. Vibration is intentionally left alone —
     * tactile wake cues don't interrupt the call audio.
     */
    private fun applyCallState(state: Int) {
        val onCall = state == TelephonyManager.CALL_STATE_OFFHOOK ||
            state == TelephonyManager.CALL_STATE_RINGING
        applyPhoneCall(onCall)
    }

    private fun applyPhoneCall(onCall: Boolean) {
        if (onCall && !phoneCallActive) {
            phoneCallActive = true
            nameSpeaker.hush()
            applyPlaybackGain()
        } else if (!onCall && phoneCallActive) {
            phoneCallActive = false
            applyPlaybackGain()
        }
    }

    private fun ringGain(onCall: Boolean): Float = alarmPlaybackGain(
        onCall = onCall,
        challengeDuckingActive = challengeAudioDuckingActive,
        challengeDuckPercent = challengeAudioDuckPercent,
        rampGain = playbackRampGain
    )

    /** What [nameSpeaker] says, or null while it has to stay quiet. */
    private fun nameToSpeak(alarm: Alarm): String? = alarm.label.takeUnless {
        phoneCallActive || preferencesManager.shouldHideLabelsOnPublicSurfaces()
    }

    private fun applyPlaybackGain() {
        val gain = ringGain(onCall = phoneCallActive) * nameSpeaker.toneGain
        try { alarmPlayback?.setVolume(gain, gain) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        autoSilenceJob?.cancel()
        backupSoundJob?.cancel()
        flashlightJob?.cancel()
        stopAlarmPlayback()
        swipeWatcher.stop()
        handOverUnprotectedRing()
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

}
