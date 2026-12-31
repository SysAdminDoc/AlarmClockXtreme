package com.sysadmindoc.alarmclock.ui.settings

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.SearchTarget
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary

/** One setting, by the label it has on screen and the pane it is on. */
internal data class SettingsSearchEntry(
    @StringRes val labelRes: Int,
    val paneId: String,
    /** Searched too, never shown. */
    @StringRes val descriptionRes: Int?,
    /** What to scroll to when the setting has no row of its own, or none until another one is on. */
    @StringRes val nearRes: Int?
)

private class PaneIndex(private val paneId: String) {
    val entries = mutableListOf<SettingsSearchEntry>()

    fun setting(@StringRes label: Int, @StringRes description: Int? = null, @StringRes near: Int? = null) {
        entries += SettingsSearchEntry(label, paneId, description, near)
    }
}

private fun pane(id: String, fill: PaneIndex.() -> Unit) = PaneIndex(id).apply(fill).entries

/** Every setting and section, in screen order. SettingsSearchTest fails when a row is missing here. */
internal val settingsSearchIndex: List<SettingsSearchEntry> = listOf(
    pane("readiness") {
        setting(R.string.settings_process_exits, R.string.settings_process_exits_description)
        setting(R.string.settings_diagnostics, R.string.settings_diagnostics_description)
        setting(R.string.alarm_help_title, R.string.alarm_help_subtitle)
        setting(R.string.settings_incident_history, R.string.settings_incident_empty, near = R.string.settings_diagnostics)
        setting(R.string.settings_at_a_glance, R.string.settings_at_a_glance_description)
        setting(R.string.settings_wake_readiness)
        setting(R.string.settings_on_call_mode, R.string.settings_on_call_mode_description)
        setting(R.string.settings_on_call_ring_through, R.string.settings_on_call_mode_toggle_description)
        setting(R.string.settings_pause_alarms, R.string.settings_pause_description)
        setting(R.string.vacation_mode, R.string.settings_vacation_description)
        setting(R.string.settings_enable_vacation, R.string.settings_enable_vacation_description)
        setting(R.string.settings_starts)
        setting(R.string.settings_ends)
        setting(R.string.settings_cover_display, R.string.settings_cover_display_ring_off)
        setting(R.string.settings_battery_optimization, R.string.settings_battery_ready_description, near = R.string.settings_wake_readiness)
    },
    pane("defaults") {
        setting(R.string.settings_alarm_defaults, R.string.settings_alarm_defaults_description)
        setting(R.string.format_24h, R.string.settings_24h_description)
        setting(R.string.settings_alarm_status_icon, R.string.settings_alarm_status_icon_description)
        setting(R.string.settings_hide_public_labels, R.string.settings_hide_public_labels_description)
        setting(R.string.settings_next_alarm_notification_lead, R.string.settings_next_alarm_notification_lead_description)
        setting(R.string.settings_live_countdown, R.string.settings_live_countdown_description)
        setting(R.string.settings_phone_speakers, R.string.settings_phone_speakers_description)
        setting(R.string.settings_alarm_volume_lock, R.string.settings_alarm_volume_lock_description)
        setting(R.string.settings_speak_timer_names, R.string.settings_speak_timer_names_description)
        setting(R.string.settings_flip_snooze, R.string.settings_flip_snooze_description)
        setting(R.string.settings_default_snooze, R.string.settings_default_snooze_description)
        setting(R.string.settings_default_volume_ramp, R.string.settings_default_volume_ramp_description)
        setting(R.string.settings_new_alarm_template, R.string.settings_new_alarm_template_set_description)
        setting(R.string.saved_references_title, R.string.saved_references_settings_description)
        setting(R.string.auto_silence, R.string.settings_auto_silence_description)
        setting(R.string.settings_auto_snooze_on_timeout, R.string.settings_auto_snooze_on_timeout_description, near = R.string.auto_silence)
        setting(R.string.settings_low_battery_failsafe, R.string.settings_low_battery_failsafe_description)
        setting(R.string.settings_low_battery_threshold, near = R.string.settings_low_battery_failsafe)
        setting(R.string.settings_low_battery_window, near = R.string.settings_low_battery_failsafe)
        setting(R.string.settings_dashboard, R.string.settings_dashboard_description)
        setting(R.string.show_weather, R.string.settings_show_weather_description)
        setting(R.string.show_calendar, R.string.settings_show_calendar_description)
        setting(R.string.settings_post_dismiss_summary, R.string.settings_post_dismiss_summary_description)
        setting(R.string.settings_first_meeting_alarm, R.string.settings_first_meeting_enabled_description)
        setting(R.string.settings_meeting_lead_time, R.string.settings_meeting_lead_description)
        setting(R.string.settings_commute_aware, R.string.settings_commute_aware_description)
        setting(R.string.settings_normal_commute, R.string.settings_normal_commute_description)
        setting(R.string.settings_weather_buffer, R.string.settings_weather_buffer_description)
        setting(R.string.settings_routes_api_key)
        setting(R.string.settings_commute_history, R.string.settings_commute_history_description)
        setting(R.string.temperature_unit, R.string.settings_temperature_description)
        setting(R.string.settings_bottom_navigation, R.string.settings_bottom_navigation_description)
        setting(R.string.settings_show_today_tab, R.string.settings_show_today_description)
        setting(R.string.settings_show_timer_tab, R.string.settings_show_timer_description)
        setting(R.string.settings_show_world_tab, R.string.settings_show_world_description)
        setting(R.string.settings_show_news_tab, R.string.settings_show_news_description)
        setting(R.string.settings_radar_tab, R.string.settings_radar_description)
    },
    pane("integrations") {
        setting(R.string.settings_webhook_integrations, R.string.settings_webhook_description)
        setting(R.string.settings_enable_webhook, R.string.settings_enable_webhook_description)
        setting(R.string.settings_webhook_url)
        setting(R.string.settings_webhook_include_labels, R.string.settings_webhook_labels_description)
        setting(R.string.settings_signing_secret)
        setting(R.string.settings_ha_title, R.string.settings_ha_description)
        setting(R.string.settings_ha_enable, R.string.settings_ha_enable_description)
        setting(R.string.settings_ha_url)
        setting(R.string.settings_ha_token)
        setting(R.string.settings_ha_ring_service)
        setting(R.string.settings_ha_snooze_service)
        setting(R.string.settings_ha_dismiss_service)
        setting(R.string.settings_public_holidays, R.string.settings_public_holidays_description)
        setting(R.string.settings_skip_holidays, R.string.settings_skip_holidays_description)
        setting(R.string.settings_country_code)
        setting(R.string.settings_region_code, R.string.settings_region_code_description)
        setting(R.string.settings_hue_sunrise, R.string.settings_hue_sunrise_description)
        setting(R.string.settings_hue_ip)
        setting(R.string.settings_hue_api_key)
        setting(R.string.settings_hue_light_ids)
        setting(R.string.settings_sunrise_brightness, R.string.settings_sunrise_look_hint, near = R.string.settings_hue_sunrise)
        setting(R.string.settings_sunrise_color, R.string.settings_sunrise_look_hint, near = R.string.settings_hue_sunrise)
        setting(R.string.settings_sunrise_test, R.string.settings_sunrise_test_hint, near = R.string.settings_hue_sunrise)
        setting(R.string.settings_dirigera_title, R.string.settings_dirigera_description)
        setting(R.string.settings_dirigera_ip)
        setting(R.string.settings_health_connect)
        setting(R.string.settings_health_read_sleep, R.string.settings_health_read_sleep_description)
        setting(R.string.settings_connections_data, R.string.settings_connections_data_description)
        setting(R.string.settings_event_apps_title, R.string.settings_event_apps_description)
        setting(R.string.settings_event_apps_field)
    },
    pane("personalization") {
        setting(R.string.settings_accent_color, R.string.settings_accent_color_description)
        setting(R.string.settings_motivational_quotes, R.string.settings_motivational_quotes_description)
        setting(R.string.settings_adaptive_difficulty, R.string.settings_adaptive_difficulty_description)
        setting(R.string.settings_dynamic_color, R.string.settings_dynamic_color_description, near = R.string.settings_accent_color)
        setting(R.string.settings_expressive_surfaces, R.string.settings_expressive_surfaces_description)
        setting(R.string.settings_reduce_motion, R.string.settings_reduce_motion_description)
        setting(R.string.settings_cover_to_snooze, R.string.settings_cover_to_snooze_description)
        setting(R.string.settings_pocket_guard, R.string.settings_pocket_guard_description)
        setting(R.string.settings_repeat_missed, R.string.settings_repeat_missed_description)
        setting(R.string.settings_cancellation_lock, R.string.settings_cancellation_lock_description)
        setting(R.string.settings_long_press_threshold, R.string.settings_long_press_threshold_description)
        setting(R.string.settings_firing_controls, R.string.settings_firing_controls_description)
        setting(R.string.settings_custom_typing_phrases)
        setting(R.string.settings_custom_phrases_only, R.string.settings_custom_phrases_only_description)
        setting(R.string.settings_challenge_bypass, R.string.settings_challenge_bypass_description)
        setting(R.string.settings_bypass_delay, near = R.string.settings_challenge_bypass)
        setting(R.string.settings_challenge_audio_ducking, R.string.settings_challenge_audio_ducking_description)
        setting(R.string.settings_challenge_idle_resume, R.string.settings_challenge_idle_resume_description, near = R.string.settings_challenge_audio_ducking)
        setting(R.string.settings_bedtime_checklist)
    },
    pane("backup") {
        setting(R.string.settings_backup_restore, R.string.settings_backup_restore_description)
        setting(R.string.settings_export, near = R.string.settings_backup_restore)
        setting(R.string.settings_import, near = R.string.settings_backup_restore)
        setting(R.string.settings_encrypt_export, near = R.string.settings_backup_restore)
        setting(R.string.settings_decrypt_import, near = R.string.settings_backup_restore)
        setting(R.string.settings_import_fossify, near = R.string.settings_backup_restore)
    },
    pane("utilities") {
        setting(R.string.settings_language, R.string.settings_language_description)
        setting(R.string.settings_alarm_statistics, R.string.settings_alarm_statistics_description)
        setting(R.string.nav_stopwatch, R.string.settings_stopwatch_description)
        setting(R.string.nav_bedtime, R.string.settings_bedtime_description)
        setting(R.string.settings_night_clock, R.string.settings_night_clock_description)
        setting(R.string.settings_export_support_bundle, R.string.settings_support_bundle_description)
        setting(R.string.about, R.string.settings_about_description)
        setting(R.string.settings_version)
        setting(R.string.settings_update_check, R.string.settings_update_check_description)
        setting(R.string.settings_update_check_now, near = R.string.settings_update_check)
        setting(R.string.settings_device)
        setting(R.string.settings_android)
        setting(R.string.settings_license)
        setting(R.string.settings_source)
        setting(R.string.settings_share_crash_log, R.string.settings_share_crash_log_description)
    }
).flatten()

/** The settings this phone has: the cover display and app closures need hardware or an Android version. */
internal fun settingsOnThisPhone(hasCoverDisplay: Boolean): List<SettingsSearchEntry> = settingsSearchIndex.filter {
    when (it.labelRes) {
        R.string.settings_cover_display -> hasCoverDisplay
        R.string.settings_process_exits -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        R.string.settings_dynamic_color -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        R.string.settings_live_countdown -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
        else -> true
    }
}

/** Settings with every word of [query] in the label or description, best label matches first. */
internal fun searchSettings(
    query: String,
    entries: List<SettingsSearchEntry>,
    text: (Int) -> String
): List<SettingsSearchEntry> {
    val typed = query.trim()
    val words = typed.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return entries.mapNotNull { entry ->
        val label = text(entry.labelRes)
        val everything = label + "\n" + entry.descriptionRes?.let(text).orEmpty()
        when {
            words.any { !everything.contains(it, ignoreCase = true) } -> null
            label.startsWith(typed, ignoreCase = true) -> entry to 0
            words.all { label.contains(it, ignoreCase = true) } -> entry to 1
            else -> entry to 2
        }
    }.sortedBy { it.second }.map { it.first }
}

/**
 * Scrolls down the pane until the row for [target] turns up. Rows further down
 * don't exist until their part of the list is on screen, so there is nothing to
 * jump to by position. Returns false when the pane has no such row.
 */
internal suspend fun LazyListState.scrollTo(target: SearchTarget): Boolean {
    withFrameNanos { }
    for (index in 0 until layoutInfo.totalItemsCount) {
        scrollToItem(index)
        // One frame to lay the rows out, one for the row to say it is there.
        repeat(2) { withFrameNanos { } }
        if (target.found) return true
    }
    return false
}

@Composable
internal fun SettingsSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(stringResource(R.string.settings_search)) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = TextMuted) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Clear, stringResource(R.string.alarmlist_clear_search), tint = TextMuted)
                }
            }
        },
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        singleLine = true,
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
internal fun SettingsSearchResults(
    query: String,
    results: List<SettingsSearchEntry>,
    paneTitle: (String) -> Int,
    onOpen: (SettingsSearchEntry) -> Unit
) {
    if (results.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_search_empty, query.trim()),
            color = TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(vertical = 14.dp)
        )
        return
    }
    Column {
        results.forEachIndexed { index, entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Button) { onOpen(entry) }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(entry.labelRes),
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(paneTitle(entry.paneId)),
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (index < results.lastIndex) HorizontalDivider(color = TextMuted.copy(alpha = 0.16f))
        }
    }
}
