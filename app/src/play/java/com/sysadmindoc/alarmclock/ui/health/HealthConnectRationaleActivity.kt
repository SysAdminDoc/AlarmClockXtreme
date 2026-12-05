package com.sysadmindoc.alarmclock.ui.health

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.AlarmClockXtremeTheme
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary

/**
 * What Health Connect opens when someone asks why the app wants sleep data.
 * Health Connect won't show its permission screen to an app without this
 * screen (#72), so it is reached from the rationale action on Android 13 and
 * lower and from the permission-usage alias on Android 14 and later.
 */
class HealthConnectRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AlarmClockXtremeTheme {
                HealthConnectRationaleScreen(
                    onOpenPolicy = ::openPrivacyPolicy,
                    onClose = ::finish
                )
            }
        }
    }

    private fun openPrivacyPolicy() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.health_rationale_no_browser, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val PRIVACY_POLICY_URL =
            "https://github.com/SysAdminDoc/AlarmClockXtreme/blob/main/PRIVACY_POLICY.html"
    }
}

@Composable
private fun HealthConnectRationaleScreen(onOpenPolicy: () -> Unit, onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Bedtime,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.size(10.dp))
            Text(
                text = stringResource(R.string.health_rationale_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
        }
        AppSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            RationalePoint(
                R.string.health_rationale_what_title,
                R.string.health_rationale_what_body
            )
            RationalePoint(
                R.string.health_rationale_use_title,
                R.string.health_rationale_use_body
            )
            RationalePoint(
                R.string.health_rationale_share_title,
                R.string.health_rationale_share_body
            )
            RationalePoint(
                R.string.health_rationale_revoke_title,
                R.string.health_rationale_revoke_body
            )
        }
        OutlinedButton(
            onClick = onOpenPolicy,
            shape = AppButtonShape,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(R.string.health_rationale_policy))
        }
        Button(
            onClick = onClose,
            shape = AppButtonShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.health_rationale_close))
        }
    }
}

@Composable
private fun RationalePoint(titleRes: Int, bodyRes: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Text(
            text = stringResource(bodyRes),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
    }
}
