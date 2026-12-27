package com.sysadmindoc.alarmclock.ui.settings

import android.content.Context
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantLastCall
import com.sysadmindoc.alarmclock.integration.homeassistant.HomeAssistantTestResult
import com.sysadmindoc.alarmclock.service.WebhookEvent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What Home Assistant made of a call or a test, for the line beside Test. */
internal fun homeAssistantResultText(context: Context, result: HomeAssistantTestResult): String = when (result) {
    HomeAssistantTestResult.Success -> context.getString(R.string.settings_ha_accepted)
    HomeAssistantTestResult.MissingUrl -> context.getString(R.string.settings_ha_missing_url)
    HomeAssistantTestResult.PlainHttpBlocked -> context.getString(R.string.settings_ha_plain_http)
    HomeAssistantTestResult.InvalidUrl -> context.getString(R.string.settings_ha_invalid_url)
    HomeAssistantTestResult.MissingToken -> context.getString(R.string.settings_ha_missing_token)
    HomeAssistantTestResult.LocalNetworkPermissionRequired ->
        context.getString(R.string.settings_ha_network_description)
    HomeAssistantTestResult.AdvancedProtectionBlocked -> context.getString(R.string.settings_ha_advanced_protection)
    HomeAssistantTestResult.Unauthorized -> context.getString(R.string.settings_ha_unauthorized)
    // What Home Assistant answers for a service it doesn't have, or one it needs an entity for.
    HomeAssistantTestResult.HttpError(400) -> context.getString(R.string.settings_ha_bad_request)
    is HomeAssistantTestResult.HttpError -> context.getString(R.string.settings_ha_http_error, result.code)
    HomeAssistantTestResult.NetworkError -> context.getString(R.string.settings_ha_network_error)
    HomeAssistantTestResult.NoAnswer -> context.getString(R.string.settings_ha_no_answer)
    is HomeAssistantTestResult.NotAService -> context.getString(R.string.settings_ha_not_a_service, result.typed)
    is HomeAssistantTestResult.Missing ->
        context.getString(R.string.settings_ha_missing, result.names.joinToString())
}

/** "On alarm ring, Dec 23, 2026, 6:30 AM: Home Assistant accepted it." */
internal fun homeAssistantLastCallText(context: Context, call: HomeAssistantLastCall): String {
    val event = when (call.event) {
        WebhookEvent.AlarmSnoozed -> R.string.settings_ha_snooze_service
        WebhookEvent.AlarmDismissed -> R.string.settings_ha_dismiss_service
        else -> R.string.settings_ha_ring_service
    }
    val time = Instant.ofEpochMilli(call.atMillis)
        .atZone(ZoneId.systemDefault())
        .format(
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(context.resources.configuration.locales[0])
        )
    return context.getString(
        R.string.settings_ha_last_call,
        context.getString(event),
        time,
        homeAssistantResultText(context, call.result)
    )
}
