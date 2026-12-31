package com.sysadmindoc.alarmclock.service

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.job
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf

/**
 * Destroys the service and waits for the work it had started.
 *
 * onDestroy cancels that work, but a step already running finishes on its own
 * thread. If the test ends first, the step finds the test's app gone and
 * throws, and the next test that uses runTest is the one that fails.
 */
internal fun AlarmService.destroyAndWait() {
    onDestroy()
    val scope = AlarmService::class.java.getDeclaredField("serviceScope")
        .apply { isAccessible = true }
        .get(this) as CoroutineScope
    val work = scope.coroutineContext.job
    val deadline = System.nanoTime() + 20_000_000_000L
    while (!work.isCompleted && System.nanoTime() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }
    assertTrue("the service was still working after it was destroyed", work.isCompleted)
}
