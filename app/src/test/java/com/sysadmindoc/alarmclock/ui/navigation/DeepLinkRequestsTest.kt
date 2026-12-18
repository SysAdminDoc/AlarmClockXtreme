package com.sysadmindoc.alarmclock.ui.navigation

import android.app.Application
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A launcher shortcut tapped while the app was already open on top arrived
 * through onNewIntent and went nowhere: the navigation effect only ever read
 * the launch intent, so a second link, or the same link again, changed
 * nothing it was keyed on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DeepLinkRequestsTest {

    private val timer = Uri.parse("acx://navigate/timer")

    @Test
    fun `the same link sent again is a new request`() {
        val requests = DeepLinkRequests()

        requests.offer(timer)
        val first = requests.pending
        requests.consumed(first!!.first)
        requests.offer(timer)

        val second = requests.pending
        assertEquals(timer, second?.second)
        assertNotEquals("the effect key must change", first, second)
    }

    @Test
    fun `a link that arrives before the last one is consumed replaces it`() {
        val requests = DeepLinkRequests()
        requests.offer(timer)
        val stale = requests.pending!!.first

        requests.offer(Uri.parse("acx://navigate/bedtime"))
        requests.consumed(stale)

        assertEquals(Uri.parse("acx://navigate/bedtime"), requests.pending?.second)
    }

    @Test
    fun `consuming the current request clears it`() {
        val requests = DeepLinkRequests()
        requests.offer(timer)

        requests.consumed(requests.pending!!.first)

        assertNull(requests.pending)
    }

    @Test
    fun `other links are left for the share importer`() {
        val requests = DeepLinkRequests()

        assertFalse(requests.offer(Uri.parse("acx://alarm/abc")))
        assertFalse(requests.offer(Uri.parse("https://navigate/timer")))
        assertFalse(requests.offer(null))
        assertNull(requests.pending)
        assertTrue(requests.offer(timer))
    }
}
