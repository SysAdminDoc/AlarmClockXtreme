package com.sysadmindoc.alarmclock.ui.permissions

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Asks when called. [dialogBlocked] is true once Android has stopped showing its dialog. */
@Stable
internal class PermissionRequest(
    val dialogBlocked: Boolean,
    private val ask: () -> Unit
) {
    operator fun invoke() = ask()
}

/**
 * Asks for [permissions]. After a second "Don't allow" Android answers "no" by
 * itself without showing anything, so that silent answer opens the app's page
 * in system settings, the only place left to allow it.
 *
 * [onAnswer] runs after every answer, and the caller re-reads the grant.
 * [onAllowedInSettings] runs when someone comes back from that page with
 * everything allowed.
 */
@Composable
internal fun rememberPermissionRequest(
    vararg permissions: String,
    openSettings: (Context) -> Unit = ::openAppSettings,
    onAllowedInSettings: () -> Unit = {},
    onAnswer: () -> Unit
): PermissionRequest {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val key = permissions.joinToString()
    val refusals = remember(context) { PermissionRefusals(context) }
    var dialogBlocked by rememberSaveable(key) { mutableStateOf(false) }
    // What was missing, and what Android was ready to explain, when it was last
    // asked. Saved, because the phone can be turned while the dialog is up.
    var missingBefore by rememberSaveable(key) { mutableStateOf("") }
    var explainableBefore by rememberSaveable(key) { mutableStateOf("") }
    var settingsVisit by rememberSaveable(key) { mutableStateOf(SettingsVisit.NONE) }
    val allowedInSettings by rememberUpdatedState(onAllowedInSettings)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { answers ->
        val missing = missingBefore.split(',')
        val explainable = explainableBefore.split(',')
        // An empty answer means the request was interrupted, not refused.
        val results = answers.filterKeys { it in missing }.map { (permission, granted) ->
            PermissionAnswer(
                granted = granted,
                explainableBefore = permission in explainable,
                explainableAfter = activity.canExplain(permission),
                refusedEarlier = refusals.contains(permission)
            )
        }
        answers.forEach { (permission, granted) -> refusals.note(permission, refused = !granted) }
        dialogBlocked = activity != null && noDialogNextTime(results)
        onAnswer()
        if (activity != null && answeredWithoutADialog(results)) {
            settingsVisit = SettingsVisit.OPENING
            openSettings(context)
        }
    }

    DisposableEffect(lifecycleOwner, key) {
        val observer = LifecycleEventObserver { _, event ->
            // Android delivers the answer just before ON_RESUME, so only a
            // resume after the app left the screen is the way back.
            if (event == Lifecycle.Event.ON_STOP && settingsVisit == SettingsVisit.OPENING) {
                settingsVisit = SettingsVisit.AWAY
            } else if (event == Lifecycle.Event.ON_RESUME && settingsVisit == SettingsVisit.AWAY) {
                settingsVisit = SettingsVisit.NONE
                if (permissions.all { context.isAllowed(it) }) {
                    dialogBlocked = false
                    allowedInSettings()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return PermissionRequest(dialogBlocked) {
        val missing = permissions.filterNot { context.isAllowed(it) }
        missingBefore = missing.joinToString(",")
        explainableBefore = missing.filter { activity.canExplain(it) }.joinToString(",")
        launcher.launch(arrayOf(*permissions))
    }
}

private enum class SettingsVisit { NONE, OPENING, AWAY }

/** What is known about one permission once Android has answered. */
internal data class PermissionAnswer(
    val granted: Boolean,
    /** `shouldShowRequestPermissionRationale` before asking. */
    val explainableBefore: Boolean,
    /** The same, after the answer. */
    val explainableAfter: Boolean,
    val refusedEarlier: Boolean
)

/**
 * Whether Android refused by itself, with no dialog. It offers to explain a
 * permission after the first refusal and stops after the second. A refusal
 * with no offer before or after it can still be a dialog that was closed
 * without an answer, but only the first time.
 */
internal fun answeredWithoutADialog(answers: List<PermissionAnswer>): Boolean =
    answers.isNotEmpty() && answers.all {
        !it.granted && !it.explainableBefore && !it.explainableAfter && it.refusedEarlier
    }

/** Whether that answer was the last one Android will show a dialog for. */
internal fun noDialogNextTime(answers: List<PermissionAnswer>): Boolean =
    answers.isNotEmpty() && answers.all {
        !it.granted && !it.explainableAfter && (it.explainableBefore || it.refusedEarlier)
    }

/** Remembers which permissions were refused before, since Android won't say. */
internal class PermissionRefusals(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun contains(permission: String): Boolean = prefs.getBoolean(permission, false)

    fun note(permission: String, refused: Boolean) = prefs.edit {
        if (refused) putBoolean(permission, true) else remove(permission)
    }

    private companion object {
        const val PREFS = "permission_refusals"
    }
}

private fun Activity?.canExplain(permission: String): Boolean =
    this != null && ActivityCompat.shouldShowRequestPermissionRationale(this, permission)

private fun Context.isAllowed(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
