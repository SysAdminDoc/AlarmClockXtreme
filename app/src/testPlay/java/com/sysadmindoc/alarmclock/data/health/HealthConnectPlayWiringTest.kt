package com.sysadmindoc.alarmclock.data.health

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.health.connect.client.HealthConnectClient
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.ui.health.HealthConnectRationaleActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #72: Health Connect only shows its permission screen to an app that
 * declares where its sleep-data rationale lives, and the card must route
 * every availability state somewhere that can actually open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HealthConnectPlayWiringTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun rationaleActionOpensTheRationaleScreen() {
        val intent = Intent("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE")
            .setPackage(context.packageName)
        val matches = context.packageManager.queryIntentActivities(intent, 0)

        assertEquals(1, matches.size)
        val info = matches.single().activityInfo
        assertEquals(HealthConnectRationaleActivity::class.java.name, info.name)
        assertTrue("Health Connect starts it from its own process", info.exported)
    }

    @Test
    fun permissionUsageAliasIsDeclaredForAndroid14() {
        val intent = Intent("android.intent.action.VIEW_PERMISSION_USAGE")
            .addCategory("android.intent.category.HEALTH_PERMISSIONS")
            .setPackage(context.packageName)
        val matches = context.packageManager.queryIntentActivities(intent, 0)

        assertEquals(1, matches.size)
        val info = matches.single().activityInfo
        assertTrue(
            "alias lands on the rationale screen: ${info.name} / ${info.targetActivity}",
            HealthConnectRationaleActivity::class.java.name in listOf(info.name, info.targetActivity)
        )
        assertTrue(info.exported)
        assertEquals("android.permission.START_VIEW_PERMISSION_USAGE", info.permission)
    }

    @Test
    fun readSleepIsTheOnlyHealthPermissionRequested() {
        val requested = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty()
            .filter { it.startsWith("android.permission.health.") }

        assertEquals(listOf("android.permission.health.READ_SLEEP"), requested)
        assertEquals(
            setOf("android.permission.health.READ_SLEEP"),
            PlayHealthConnectSleepRepository(context).requiredPermissions
        )
    }

    @Test
    fun sdkStatusMapsToCardAvailability() {
        assertEquals(
            HealthConnectAvailability.AVAILABLE,
            PlayHealthConnectSleepRepository.availabilityFor(HealthConnectClient.SDK_AVAILABLE)
        )
        assertEquals(
            HealthConnectAvailability.PROVIDER_UPDATE_REQUIRED,
            PlayHealthConnectSleepRepository.availabilityFor(
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED
            )
        )
        assertEquals(
            HealthConnectAvailability.UNAVAILABLE,
            PlayHealthConnectSleepRepository.availabilityFor(HealthConnectClient.SDK_UNAVAILABLE)
        )
    }

    @Test
    fun android14OpensThisAppsPageFirstThenHealthConnectHome() {
        val intents = PlayHealthConnectSleepRepository.manageAccessIntents(34, "com.example.app")

        assertEquals(2, intents.size)
        assertEquals(PlayHealthConnectSleepRepository.ACTION_MANAGE_HEALTH_PERMISSIONS, intents[0].action)
        assertEquals("com.example.app", intents[0].getStringExtra(Intent.EXTRA_PACKAGE_NAME))
        assertEquals("android.health.connect.action.HEALTH_HOME_SETTINGS", intents[1].action)
    }

    @Test
    fun android13AndLowerOpenHealthConnectHome() {
        val intents = PlayHealthConnectSleepRepository.manageAccessIntents(33, "com.example.app")

        assertEquals(listOf("androidx.health.ACTION_HEALTH_CONNECT_SETTINGS"), intents.map { it.action })
    }

    @Test
    fun installGoesToThePlayStoreThenTheWebPage() {
        val intents = PlayHealthConnectSleepRepository.installIntents("com.example.app")

        assertEquals(2, intents.size)
        val store = intents[0]
        assertEquals(Intent.ACTION_VIEW, store.action)
        assertEquals("com.android.vending", store.`package`)
        assertEquals("market", store.data?.scheme)
        assertEquals("com.google.android.apps.healthdata", store.data?.getQueryParameter("id"))
        assertEquals("com.example.app", store.getStringExtra("callerId"))
        val web = intents[1]
        assertEquals("https", web.data?.scheme)
        assertEquals("play.google.com", web.data?.host)
        assertEquals("com.google.android.apps.healthdata", web.data?.getQueryParameter("id"))
    }
}
