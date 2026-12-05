package com.sysadmindoc.alarmclock.data.health

/** What the Health Connect card's access button does right now. */
enum class HealthConnectAccessAction {
    /** Show Health Connect's own permission screen. */
    REQUEST_PERMISSION,

    /**
     * Open Health Connect itself: to review access that is already granted, or
     * after a request came back without it, because Health Connect stops
     * showing its screen once the user has said no.
     */
    OPEN_HEALTH_CONNECT,

    /** Android 13 and lower without a current Health Connect app: open the store. */
    INSTALL_OR_UPDATE,

    /** Nothing can help on this device or in this build. */
    NONE
}

object HealthConnectAccess {
    fun actionFor(
        summary: HealthConnectSleepSummary,
        requestReturnedWithoutGrant: Boolean
    ): HealthConnectAccessAction = when (summary.availability) {
        HealthConnectAvailability.AVAILABLE -> when {
            summary.permissionGranted -> HealthConnectAccessAction.OPEN_HEALTH_CONNECT
            requestReturnedWithoutGrant -> HealthConnectAccessAction.OPEN_HEALTH_CONNECT
            else -> HealthConnectAccessAction.REQUEST_PERMISSION
        }
        HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED -> HealthConnectAccessAction.INSTALL_OR_UPDATE
        HealthConnectAvailability.UNAVAILABLE,
        HealthConnectAvailability.NOT_INCLUDED -> HealthConnectAccessAction.NONE
    }
}
