package com.sysadmindoc.alarmclock.ui.permissions

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

/**
 * A button that asks for one runtime permission, or opens the app's system
 * settings once Android has stopped showing the dialog. [onResult] runs after
 * every answer so the caller can re-read the grant.
 */
@Composable
internal fun PermissionRequestButton(
    permission: String,
    label: String,
    onResult: () -> Unit,
    modifier: Modifier = Modifier
) {
    val request = rememberPermissionRequest(permission, onAllowedInSettings = onResult, onAnswer = onResult)
    OutlinedButton(
        onClick = { request() },
        shape = AppButtonShape,
        modifier = modifier
    ) {
        Text(if (request.dialogBlocked) stringResource(R.string.permission_open_app_settings) else label)
    }
}

/**
 * Read after a "Don't allow": whether Android has stopped showing the
 * permission dialog for [permission], so asking again does nothing.
 */
internal fun permissionDialogBlocked(activity: Activity?, permission: String): Boolean =
    activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)

/** Opens this app's page in system settings, where a blocked permission can still be turned on. */
internal fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    )
}
