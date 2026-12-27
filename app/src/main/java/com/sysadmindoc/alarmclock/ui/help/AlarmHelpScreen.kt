package com.sysadmindoc.alarmclock.ui.help

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.readiness.AlarmBlockers
import com.sysadmindoc.alarmclock.data.readiness.DoNotDisturb
import com.sysadmindoc.alarmclock.domain.AlarmReason
import com.sysadmindoc.alarmclock.domain.LastAlarm
import com.sysadmindoc.alarmclock.ui.components.AlarmClockHeroHeader
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.shareExport
import com.sysadmindoc.alarmclock.ui.settings.formatIncidentTimestamp
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SnoozeYellow
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import com.sysadmindoc.alarmclock.worker.AlarmHealthIssue
import kotlinx.coroutines.launch

/** Opened from a missed-alarm notice and from Settings, for whoever just overslept. */
@Composable
fun AlarmHelpScreen(
    onNavigateBack: () -> Unit,
    onOpenChecklist: () -> Unit,
    viewModel: AlarmHelpViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preparing by viewModel.preparingBundle.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    val subject = stringResource(R.string.settings_support_bundle_subject)
    val chooserTitle = stringResource(R.string.settings_share_support_bundle)
    fun say(message: Int) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    AlarmHelpContent(
        state = state,
        preparingBundle = preparing,
        onNavigateBack = onNavigateBack,
        onOpenChecklist = onOpenChecklist,
        onShareBundle = {
            scope.launch {
                val bundle = viewModel.createBundle()
                if (bundle == null) {
                    say(R.string.settings_support_export_failed)
                } else if (!context.shareExport(bundle, subject, chooserTitle)) {
                    say(R.string.settings_share_unavailable)
                }
            }
        },
        onOpenIssue = {
            val issue = alarmIssueUri(
                version = BuildConfig.VERSION_NAME,
                phone = "${Build.MANUFACTURER} ${Build.MODEL}",
                android = Build.VERSION.RELEASE
            )
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, issue))
            } catch (_: ActivityNotFoundException) {
                say(R.string.alarm_help_no_browser)
            }
        }
    )
}

/** The names match the field ids in `.github/ISSUE_TEMPLATE/alarm-didnt-ring.yml`. */
internal fun alarmIssueUri(version: String, phone: String, android: String): Uri =
    Uri.parse("https://github.com/SysAdminDoc/AlarmClockXtreme/issues/new").buildUpon()
        .appendQueryParameter("template", "alarm-didnt-ring.yml")
        .appendQueryParameter("version", version)
        .appendQueryParameter("phone", phone)
        .appendQueryParameter("android", android)
        .build()

@Composable
internal fun alarmReasonText(reason: AlarmReason, minutes: Int? = null): String =
    if (reason == AlarmReason.STOPPED_UNANSWERED && minutes != null) {
        pluralStringResource(R.plurals.alarm_reason_unanswered_after, minutes, minutes)
    } else {
        stringResource(reason.textRes)
    }

@Composable
internal fun AlarmHelpContent(
    state: AlarmHelpState,
    preparingBundle: Boolean,
    onNavigateBack: () -> Unit,
    onOpenChecklist: () -> Unit,
    onShareBundle: () -> Unit,
    onOpenIssue: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "help-header") {
            AlarmClockHeroHeader(
                title = stringResource(R.string.alarm_help_title),
                subtitle = stringResource(R.string.alarm_help_subtitle),
                onBack = onNavigateBack,
                backContentDescription = stringResource(R.string.common_back)
            )
        }
        // Empty cards would read as "no alarm yet" and "nothing wrong" for a moment.
        if (state.loaded) {
            item(key = "help-last") { LastAlarmCard(state.lastAlarm, state.use24Hour) }
            item(key = "help-now") { RightNowCard(state, onOpenChecklist) }
        }
        item(key = "help-report") { StillWrongCard(preparingBundle, onShareBundle, onOpenIssue) }
    }
}

@Composable
private fun LastAlarmCard(last: LastAlarm?, use24Hour: Boolean) {
    HelpCard(R.string.alarm_help_last_title) {
        if (last == null) {
            HelpText(stringResource(R.string.alarm_help_last_empty))
            return@HelpCard
        }
        Text(
            text = stringResource(
                R.string.alarm_help_last_due,
                last.label.ifBlank { stringResource(R.string.notif_alarm_title) },
                formatIncidentTimestamp(last.dueAt, use24Hour)
            ),
            color = TextPrimary,
            style = MaterialTheme.typography.titleSmall
        )
        HelpText(alarmReasonText(last.reason, last.minutes))
        last.alsoWrong.forEach { HelpLine(alarmReasonText(it), Icons.Default.Warning, SnoozeYellow) }
    }
}

@Composable
private fun RightNowCard(state: AlarmHelpState, onOpenChecklist: () -> Unit) {
    val blocked = blockerLines(state.alarmsOn, state.blockers, state.use24Hour) +
        state.phoneIssues.map { issueText(it) }
    HelpCard(R.string.alarm_help_now_title) {
        if (blocked.isEmpty()) {
            HelpLine(stringResource(R.string.alarm_help_now_clear), Icons.Default.CheckCircle, DismissGreen)
        }
        blocked.forEach { HelpLine(it, Icons.Default.Warning, SnoozeYellow) }
        val volume = state.blockers.alarmVolume
        val loudest = state.blockers.alarmVolumeMax
        if (volume != null && loudest != null && !state.blockers.volumeIsLow) {
            HelpLine(
                stringResource(R.string.alarm_help_volume, volume, loudest),
                Icons.Default.Info,
                TextMuted
            )
        }
        OutlinedButton(onClick = onOpenChecklist, shape = AppButtonShape) {
            Text(stringResource(R.string.alarm_help_checklist))
        }
    }
}

@Composable
private fun blockerLines(alarmsOn: Int, blockers: AlarmBlockers, use24Hour: Boolean): List<String> = buildList {
    if (alarmsOn == 0) add(stringResource(R.string.alarm_help_none_on))
    if (blockers.pausedUntil > 0L) {
        add(stringResource(R.string.alarm_help_paused, formatIncidentTimestamp(blockers.pausedUntil, use24Hour)))
    }
    if (blockers.awayUntil > 0L) {
        add(stringResource(R.string.alarm_help_away, formatIncidentTimestamp(blockers.awayUntil, use24Hour)))
    }
    if (blockers.doNotDisturb == DoNotDisturb.TOTAL_SILENCE) add(stringResource(R.string.alarm_help_silenced))
    val volume = blockers.alarmVolume
    val loudest = blockers.alarmVolumeMax
    if (volume != null && loudest != null && blockers.volumeIsLow) {
        add(stringResource(R.string.alarm_help_volume_low, volume, loudest))
    }
}

@Composable
private fun issueText(issue: AlarmHealthIssue): String =
    issue.manufacturer?.let { stringResource(issue.messageRes, it) } ?: stringResource(issue.messageRes)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StillWrongCard(preparing: Boolean, onShareBundle: () -> Unit, onOpenIssue: () -> Unit) {
    HelpCard(R.string.alarm_help_report_title) {
        HelpText(stringResource(R.string.alarm_help_report_body))
        HelpText(stringResource(R.string.alarm_help_report_privacy))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Button(onClick = onShareBundle, enabled = !preparing, shape = AppButtonShape) {
                Text(
                    stringResource(
                        if (preparing) R.string.alarm_help_preparing_bundle else R.string.alarm_help_share_bundle
                    )
                )
            }
            OutlinedButton(onClick = onOpenIssue, shape = AppButtonShape) {
                Text(stringResource(R.string.alarm_help_open_issue))
            }
        }
    }
}

@Composable
private fun HelpCard(title: Int, content: @Composable () -> Unit) {
    AppSurfaceCard(modifier = Modifier.padding(horizontal = 16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppSectionTitle(title = stringResource(title))
            content()
        }
    }
}

@Composable
private fun HelpText(text: String) {
    Text(text = text, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun HelpLine(text: String, icon: ImageVector, tint: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        HelpText(text)
    }
}
