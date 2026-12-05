package com.sysadmindoc.alarmclock.data.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class PlayHealthConnectSleepRepository @Inject constructor(
    @ApplicationContext private val context: Context
) : HealthConnectSleepRepository {
    override val requiredPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class)
    )

    override fun createPermissionRequestContract(): ActivityResultContract<Set<String>, Set<String>> =
        PermissionController.createRequestPermissionResultContract()

    override fun manageAccessIntents(): List<Intent> =
        manageAccessIntents(Build.VERSION.SDK_INT, context.packageName)

    override fun installIntents(): List<Intent> = installIntents(context.packageName)

    override suspend fun readRecentSleepSummary(
        daysBack: Long,
        includeRecords: Boolean
    ): HealthConnectSleepSummary =
        withContext(Dispatchers.IO) {
            val availability = availabilityFor(HealthConnectClient.getSdkStatus(context))

            if (availability != HealthConnectAvailability.AVAILABLE) {
                return@withContext HealthConnectSleepSummary(
                    availability = availability,
                    refreshedAtMillis = System.currentTimeMillis()
                )
            }

            runCatching {
                val client = HealthConnectClient.getOrCreate(context)
                val granted = client.permissionController
                    .getGrantedPermissions()
                    .containsAll(requiredPermissions)

                if (!granted) {
                    return@runCatching HealthConnectSleepSummary(
                        availability = HealthConnectAvailability.AVAILABLE,
                        permissionGranted = false,
                        refreshedAtMillis = System.currentTimeMillis()
                    )
                }
                if (!includeRecords) {
                    return@runCatching HealthConnectSleepSummary(
                        availability = HealthConnectAvailability.AVAILABLE,
                        permissionGranted = true,
                        refreshedAtMillis = System.currentTimeMillis()
                    )
                }

                val end = Instant.now()
                val start = end.minus(Duration.ofDays(daysBack.coerceAtLeast(1L)))
                val response = client.readRecords(
                    ReadRecordsRequest<SleepSessionRecord>(
                        timeRangeFilter = TimeRangeFilter.between(start, end)
                    )
                )
                summarize(response.records)
            }.getOrElse { error ->
                HealthConnectSleepSummary(
                    availability = HealthConnectAvailability.AVAILABLE,
                    permissionGranted = false,
                    errorMessage = error.message ?: error::class.java.simpleName,
                    refreshedAtMillis = System.currentTimeMillis()
                )
            }
        }

    private fun summarize(records: List<SleepSessionRecord>): HealthConnectSleepSummary {
        val sorted = records.sortedByDescending { it.endTime }
        val sessions = sorted.map { it.toSleepSession() }
        val last = sessions.firstOrNull()

        return HealthConnectSleepSummary(
            availability = HealthConnectAvailability.AVAILABLE,
            permissionGranted = true,
            sessionsRead = sorted.size,
            recentSessions = sessions,
            lastSessionStartMillis = last?.startMillis,
            lastSessionEndMillis = last?.endMillis,
            lastSessionDurationMinutes = last?.durationMinutes,
            asleepStageMinutes = last?.asleepStageMinutes ?: 0,
            lightStageMinutes = last?.lightStageMinutes ?: 0,
            deepStageMinutes = last?.deepStageMinutes ?: 0,
            remStageMinutes = last?.remStageMinutes ?: 0,
            awakeStageMinutes = last?.awakeStageMinutes ?: 0,
            unknownStageMinutes = last?.unknownStageMinutes ?: 0,
            refreshedAtMillis = System.currentTimeMillis()
        )
    }

    private fun SleepSessionRecord.toSleepSession(): HealthConnectSleepSession {
        val stageTotals = stages.fold(StageTotals()) { totals, stage ->
            val minutes = Duration.between(stage.startTime, stage.endTime)
                .toMinutes()
                .coerceAtLeast(0)
            when (stage.stage) {
                SleepSessionRecord.STAGE_TYPE_AWAKE,
                SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
                SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> totals.copy(
                    awake = totals.awake + minutes
                )
                SleepSessionRecord.STAGE_TYPE_SLEEPING -> totals.copy(
                    asleep = totals.asleep + minutes
                )
                SleepSessionRecord.STAGE_TYPE_LIGHT -> totals.copy(
                    light = totals.light + minutes
                )
                SleepSessionRecord.STAGE_TYPE_DEEP -> totals.copy(
                    deep = totals.deep + minutes
                )
                SleepSessionRecord.STAGE_TYPE_REM -> totals.copy(
                    rem = totals.rem + minutes
                )
                else -> totals.copy(unknown = totals.unknown + minutes)
            }
        }
        return HealthConnectSleepSession(
            startMillis = startTime.toEpochMilli(),
            endMillis = endTime.toEpochMilli(),
            durationMinutes = Duration.between(startTime, endTime).toMinutes().coerceAtLeast(0),
            asleepStageMinutes = stageTotals.asleep,
            lightStageMinutes = stageTotals.light,
            deepStageMinutes = stageTotals.deep,
            remStageMinutes = stageTotals.rem,
            awakeStageMinutes = stageTotals.awake,
            unknownStageMinutes = stageTotals.unknown
        )
    }

    companion object {
        private const val ANDROID_14 = 34

        /** Android 14's per-app Health Connect permissions page. */
        const val ACTION_MANAGE_HEALTH_PERMISSIONS =
            "android.health.connect.action.MANAGE_HEALTH_PERMISSIONS"

        /** Health Connect's home screen: part of Android from 14, its own app before. */
        const val ACTION_HEALTH_HOME_SETTINGS = "android.health.connect.action.HEALTH_HOME_SETTINGS"
        const val ACTION_HEALTH_CONNECT_SETTINGS = "androidx.health.ACTION_HEALTH_CONNECT_SETTINGS"

        /** The Health Connect app Android 13 and lower install from the Play Store. */
        const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"

        fun availabilityFor(sdkStatus: Int): HealthConnectAvailability = when (sdkStatus) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED
            else -> HealthConnectAvailability.UNAVAILABLE
        }

        /**
         * Android 14 and later can open this app's own page in Health Connect;
         * everything else, and a device without that page, gets Health
         * Connect's home screen.
         */
        fun manageAccessIntents(sdkInt: Int, packageName: String): List<Intent> = buildList {
            if (sdkInt >= ANDROID_14) {
                add(
                    Intent(ACTION_MANAGE_HEALTH_PERMISSIONS)
                        .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                )
            }
            add(
                Intent(
                    if (sdkInt >= ANDROID_14) ACTION_HEALTH_HOME_SETTINGS
                    else ACTION_HEALTH_CONNECT_SETTINGS
                )
            )
        }

        /** The Play Store's Health Connect page, then the same page on the web. */
        fun installIntents(callerPackage: String): List<Intent> {
            val provider = HEALTH_CONNECT_PACKAGE
            return listOf(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=$provider&url=healthconnect%3A%2F%2Fonboarding")
                )
                    .setPackage("com.android.vending")
                    .putExtra("overlay", true)
                    .putExtra("callerId", callerPackage),
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$provider")
                )
            )
        }
    }

    private data class StageTotals(
        val asleep: Long = 0,
        val light: Long = 0,
        val deep: Long = 0,
        val rem: Long = 0,
        val awake: Long = 0,
        val unknown: Long = 0
    )
}
