package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.compose.ui.platform.LocalContext
import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sysadmindoc.alarmclock.ui.alarmfiring.dismissLockScreenIfUnlocked
import com.sysadmindoc.alarmclock.ui.alarmfiring.unlockThen
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.permissions.openAppSettings
import com.sysadmindoc.alarmclock.ui.permissions.permissionDialogBlocked
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.LocalMotionEnabled
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.stringResource

/**
 * Reports whether the phone needs its PIN right away, then once a second for
 * as long as it runs. Android stops reading NFC tags while the phone is
 * locked, and the lock can come back with no lifecycle event at all: the lock
 * timer runs out while the ringing screen keeps the display on, and a
 * fingerprint unlock gives none either. A lock that needs no PIN doesn't
 * count. It's cleared here, since the lock timer also locks a phone that
 * Smart Lock keeps unlocked, and NFC stops reading under that lock too.
 *
 * Only once two reads in a row see it. SystemUI marks the lock screen as up a
 * moment before it says whether that lock needs a PIN, and a power press puts
 * the lock up just before the ringing screen pauses. Clearing on one read
 * could bring up the PIN pad, or turn the screen straight back on.
 */
internal suspend fun watchPinLock(
    activity: Activity?,
    keyguard: KeyguardManager?,
    onChange: (Boolean) -> Unit
): Nothing {
    var noPinLockSeen = false
    while (true) {
        val needsPin = keyguard?.isDeviceLocked == true
        val noPinLock = !needsPin && keyguard?.isKeyguardLocked == true
        if (noPinLock && noPinLockSeen && activity != null) {
            dismissLockScreenIfUnlocked(activity, keyguard)
        }
        noPinLockSeen = noPinLock
        onChange(needsPin)
        delay(PIN_LOCK_RECHECK_MS)
    }
}

internal const val PIN_LOCK_RECHECK_MS = 1_000L

@Composable
fun NfcScanChallengeView(
    challenge: Challenge.NfcChallenge,
    scanStatus: String,
    tagsScanned: Int = 0
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyguard = remember(context) { context.getSystemService(KeyguardManager::class.java) }
    var locked by remember { mutableStateOf(keyguard?.isDeviceLocked == true) }
    // Starts over on every return to the ringing screen (a power press mid-ring
    // locks the phone again) and stops while it's hidden.
    LaunchedEffect(lifecycleOwner, keyguard) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            watchPinLock(activity, keyguard) { locked = it }
        }
    }
    val pulseAlpha = if (LocalMotionEnabled.current) {
        rememberInfiniteTransition(label = "nfcPulse").animateFloat(
            initialValue = 0.4f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "nfcAlpha"
        ).value
    } else {
        1f
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_tap_saved_tag_against_back))

        val nextTag = challenge.tags.getOrNull(tagsScanned)
        val progress = when {
            nextTag == null -> ""
            challenge.tags.size > 1 && nextTag.name.isNotBlank() -> stringResource(
                R.string.challenge_nfc_progress_named,
                tagsScanned + 1,
                challenge.tags.size,
                nextTag.name
            )
            challenge.tags.size > 1 ->
                stringResource(R.string.challenge_nfc_progress, tagsScanned + 1, challenge.tags.size)
            nextTag.name.isNotBlank() -> stringResource(R.string.challenge_nfc_single_named, nextTag.name)
            else -> ""
        }
        if (progress.isNotEmpty()) {
            Text(
                text = progress,
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        ChallengeIconPanel(accent = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
            Icon(
                imageVector = Icons.Default.Nfc,
                contentDescription = stringResource(R.string.alarm_edit_challenge_nfc),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha),
                modifier = Modifier.size(84.dp)
            )
        }

        if (scanStatus.isNotBlank()) {
            ChallengeNotice(
                text = scanStatus,
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        }

        // Android only reads NFC tags on an unlocked phone, and the ringing
        // screen no longer brings up the PIN pad by itself.
        if (locked && activity != null) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_nfc_unlock_first),
                accent = SnoozeYellow,
                icon = Icons.Default.Lock
            )
            Button(
                onClick = { unlockThen(activity, keyguard) { locked = false } },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = accentForeground(MaterialTheme.colorScheme.primary)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = AppButtonShape
            ) {
                Icon(Icons.Default.Lock, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.challenge_nfc_unlock_button))
            }
        }

        if (challenge.tags.isEmpty()) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_no_tag_registered_yet_any),
                accent = SnoozeYellow,
                icon = Icons.Default.Nfc
            )
        }
    }
}

@Composable
fun BarcodeScanChallengeView(
    challenge: Challenge.BarcodeChallenge,
    scanStatus: String,
    onCodeEntered: (String) -> Unit,
    onCameraFailed: () -> Unit
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun cameraAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    var cameraGranted by remember { mutableStateOf(cameraAllowed()) }
    var cameraDenied by remember { mutableStateOf(false) }
    var openSettingsInstead by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
        cameraDenied = !granted
        openSettingsInstead = !granted && permissionDialogBlocked(activity, Manifest.permission.CAMERA)
    }
    // Back from the app's settings page with the camera turned on there.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !cameraGranted && cameraAllowed()) {
                cameraGranted = true
                cameraDenied = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val lineProgress = if (LocalMotionEnabled.current) {
        rememberInfiniteTransition(label = "barcodeScan").animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
            label = "scanLine"
        ).value
    } else {
        1f
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        if (challenge.registeredValue.isBlank()) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_no_code_registered_yet_continue),
                accent = SnoozeYellow,
                icon = Icons.Default.QrCodeScanner
            )
            Button(
                onClick = { onCodeEntered("") },
                colors = ButtonDefaults.buttonColors(containerColor = DismissGreen, contentColor = accentForeground(DismissGreen)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.challenge_continue_without_saved_code))
            }
        } else {
            ChallengeSupportText(stringResource(R.string.challenge_point_camera_at_saved_code))

            if (scanStatus.isNotBlank()) {
                ChallengeNotice(
                    text = scanStatus,
                    accent = AccentRed,
                    icon = Icons.Default.WarningAmber
                )
            }

            when {
                cameraGranted -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(SurfaceDark)
                ) {
                    BarcodeCameraView(
                        onCodeRead = onCodeEntered,
                        onCameraError = { onCameraFailed() },
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.7f * lineProgress.coerceIn(0.18f, 1f))
                            .height(3.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                else -> {
                    if (cameraDenied) {
                        ChallengeNotice(
                            text = stringResource(R.string.challenge_camera_permission_barcode),
                            accent = AccentRed,
                            icon = Icons.Default.WarningAmber
                        )
                    }
                    Button(
                        onClick = {
                            if (openSettingsInstead) {
                                openAppSettingsPastLockScreen(context, activity)
                            } else {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = accentForeground(MaterialTheme.colorScheme.primary)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = AppButtonShape
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(
                                if (openSettingsInstead) R.string.permission_open_app_settings else R.string.barcode_allow_camera
                            )
                        )
                    }
                }
            }
        }
    }
}

/**
 * The ringing screen shows over the lock screen but system settings don't,
 * so a locked phone asks for the unlock first and opens settings after it.
 */
private fun openAppSettingsPastLockScreen(context: Context, activity: Activity?) {
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    if (activity != null && keyguard?.isKeyguardLocked == true) {
        keyguard.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = openAppSettings(context)
        })
    } else {
        openAppSettings(context)
    }
}


@Composable
fun PhotoMatchChallengeView(
    challenge: Challenge.PhotoMatchChallenge,
    photoMatchStatus: String,
    onTakePhoto: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_take_fresh_photo_saved_location))

        ChallengeIconPanel(accent = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
            Icon(
                imageVector = Icons.Default.PhotoCamera,
                contentDescription = stringResource(R.string.challenge_take_photo),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(72.dp)
            )
        }

        if (photoMatchStatus.isNotBlank()) {
            ChallengeNotice(
                text = photoMatchStatus,
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        }

        if (challenge.referencePhotoUri.isBlank()) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_no_reference_photo_registered_yet),
                accent = SnoozeYellow,
                icon = Icons.Default.PhotoCamera
            )
        }

        Button(
            onClick = onTakePhoto,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = accentForeground(MaterialTheme.colorScheme.primary)),
            shape = AppButtonShape
        ) {
            Icon(imageVector = Icons.Default.CameraAlt, contentDescription = stringResource(R.string.challenge_open_camera), modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.challenge_open_camera),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}


@Composable
fun WifiChallengeView(
    challenge: Challenge.WifiChallenge,
    currentSsid: String,
    wifiStatus: String
) {
    val isConnected = currentSsid.isNotBlank() &&
        (currentSsid == challenge.requiredSsid || challenge.requiredSsid.isBlank())

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_reconnect_planned_wi_fi_network))

        ChallengeIconPanel(
            accent = if (isConnected) DismissGreen.copy(alpha = 0.12f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        ) {
            Icon(
                imageVector = Icons.Default.Wifi,
                contentDescription = stringResource(R.string.challenge_wi_fi),
                tint = if (isConnected) DismissGreen else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(76.dp)
            )
        }

        if (challenge.requiredSsid.isNotBlank()) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_required_network, challenge.requiredSsid),
                accent = MaterialTheme.colorScheme.primary,
                icon = Icons.Default.Wifi
            )
        }

        ChallengeNotice(
            text = if (currentSsid.isBlank()) stringResource(R.string.alarmfiring_not_connected_to_wi_fi_yet) else stringResource(R.string.alarmfiring_connected_to, currentSsid),
            accent = if (isConnected) DismissGreen else SnoozeYellow,
            icon = Icons.Default.Wifi
        )

        if (challenge.requiredSsid.isBlank()) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_no_network_specified_yet_any),
                accent = SnoozeYellow,
                icon = Icons.Default.Wifi
            )
        }

        if (wifiStatus.isNotBlank()) {
            ChallengeNotice(
                text = wifiStatus,
                accent = SnoozeYellow,
                icon = Icons.Default.WarningAmber
            )
        }

    }
}

