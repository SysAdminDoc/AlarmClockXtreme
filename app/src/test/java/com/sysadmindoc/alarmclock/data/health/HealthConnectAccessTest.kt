package com.sysadmindoc.alarmclock.data.health

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #72: the access button has to do something that can work on every device
 * state, never relaunch a request Health Connect will answer at once.
 */
class HealthConnectAccessTest {

    private fun summary(
        availability: HealthConnectAvailability,
        granted: Boolean = false
    ) = HealthConnectSleepSummary(availability = availability, permissionGranted = granted)

    @Test
    fun availableAndNotYetAskedRequestsPermission() {
        assertEquals(
            HealthConnectAccessAction.REQUEST_PERMISSION,
            HealthConnectAccess.actionFor(summary(HealthConnectAvailability.AVAILABLE), false)
        )
    }

    @Test
    fun requestThatCameBackWithoutAccessOpensHealthConnectInstead() {
        assertEquals(
            HealthConnectAccessAction.OPEN_HEALTH_CONNECT,
            HealthConnectAccess.actionFor(summary(HealthConnectAvailability.AVAILABLE), true)
        )
    }

    @Test
    fun grantedAccessOpensHealthConnectToReviewIt() {
        assertEquals(
            HealthConnectAccessAction.OPEN_HEALTH_CONNECT,
            HealthConnectAccess.actionFor(summary(HealthConnectAvailability.AVAILABLE, granted = true), false)
        )
    }

    @Test
    fun missingOrOutdatedProviderSendsToTheStore() {
        for (unanswered in listOf(false, true)) {
            assertEquals(
                HealthConnectAccessAction.INSTALL_OR_UPDATE,
                HealthConnectAccess.actionFor(
                    summary(HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED),
                    unanswered
                )
            )
        }
    }

    @Test
    fun unsupportedDeviceAndFdroidBuildHaveNothingToOffer() {
        assertEquals(
            HealthConnectAccessAction.NONE,
            HealthConnectAccess.actionFor(summary(HealthConnectAvailability.UNAVAILABLE), false)
        )
        assertEquals(
            HealthConnectAccessAction.NONE,
            HealthConnectAccess.actionFor(summary(HealthConnectAvailability.NOT_INCLUDED), true)
        )
    }
}
