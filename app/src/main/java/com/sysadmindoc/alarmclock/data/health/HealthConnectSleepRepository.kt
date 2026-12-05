package com.sysadmindoc.alarmclock.data.health

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract

enum class HealthConnectAvailability {
    AVAILABLE,
    PROVIDER_UPDATE_REQUIRED,
    UNAVAILABLE,
    NOT_INCLUDED
}

data class HealthConnectSleepSummary(
    val availability: HealthConnectAvailability = HealthConnectAvailability.NOT_INCLUDED,
    val permissionGranted: Boolean = false,
    val sessionsRead: Int = 0,
    val recentSessions: List<HealthConnectSleepSession> = emptyList(),
    val lastSessionStartMillis: Long? = null,
    val lastSessionEndMillis: Long? = null,
    val lastSessionDurationMinutes: Long? = null,
    val asleepStageMinutes: Long = 0,
    val lightStageMinutes: Long = 0,
    val deepStageMinutes: Long = 0,
    val remStageMinutes: Long = 0,
    val awakeStageMinutes: Long = 0,
    val unknownStageMinutes: Long = 0,
    val errorMessage: String? = null,
    val refreshedAtMillis: Long = 0
) {
    val isAvailable: Boolean
        get() = availability == HealthConnectAvailability.AVAILABLE

    val hasRecentSession: Boolean
        get() = lastSessionDurationMinutes != null
}

data class HealthConnectSleepSession(
    val startMillis: Long,
    val endMillis: Long,
    val durationMinutes: Long,
    val asleepStageMinutes: Long = 0,
    val lightStageMinutes: Long = 0,
    val deepStageMinutes: Long = 0,
    val remStageMinutes: Long = 0,
    val awakeStageMinutes: Long = 0,
    val unknownStageMinutes: Long = 0
)

interface HealthConnectSleepRepository {
    val requiredPermissions: Set<String>

    fun createPermissionRequestContract(): ActivityResultContract<Set<String>, Set<String>>?

    /**
     * Health Connect's page for this app's access, most specific first; the
     * caller starts the first one the device can open. Empty when this build
     * has no Health Connect.
     */
    fun manageAccessIntents(): List<Intent>

    /** Store pages that install or update Health Connect, most specific first. */
    fun installIntents(): List<Intent>

    suspend fun readRecentSleepSummary(
        daysBack: Long = 14,
        includeRecords: Boolean = true
    ): HealthConnectSleepSummary
}
