package com.sysadmindoc.alarmclock.util

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Android 17 hands local-network access to an app below target 37 only when
 * the app doesn't list the permission. From target 37 on it has to be listed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LocalNetworkManifestTest {

    @Test
    fun `the permission is listed only once the app targets Android 17`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val listed = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty()

        assertEquals(
            context.applicationInfo.targetSdkVersion >= LocalNetworkPermission.ANDROID_17_API_LEVEL,
            LocalNetworkPermission.ACCESS_LOCAL_NETWORK in listed
        )
    }
}
