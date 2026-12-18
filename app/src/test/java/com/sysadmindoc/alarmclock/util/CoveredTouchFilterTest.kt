package com.sysadmindoc.alarmclock.util

import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_UP
import com.sysadmindoc.alarmclock.util.CoveredTouchFilter.Decision.CANCEL_THEN_DROP
import com.sysadmindoc.alarmclock.util.CoveredTouchFilter.Decision.DROP
import com.sysadmindoc.alarmclock.util.CoveredTouchFilter.Decision.PASS
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Ignore taps while covered" on the ringing screen: a gesture that starts
 * while the proximity sensor is covered never reaches the buttons, one that
 * gets covered halfway is cancelled so a held button lets go without firing,
 * and a clear sensor changes nothing.
 */
class CoveredTouchFilterTest {

    private val filter = CoveredTouchFilter()

    @Test
    fun `a tap with the sensor clear goes through untouched`() {
        assertEquals(PASS, filter.decide(ACTION_DOWN, covered = false))
        assertEquals(PASS, filter.decide(ACTION_MOVE, covered = false))
        assertEquals(PASS, filter.decide(ACTION_UP, covered = false))
    }

    @Test
    fun `a tap that starts covered is dropped to its end even after the sensor clears`() {
        assertEquals(DROP, filter.decide(ACTION_DOWN, covered = true))
        assertEquals(DROP, filter.decide(ACTION_MOVE, covered = true))
        // Uncovered mid-gesture: the buttons never saw a down, so the rest
        // of this gesture must not reach them either.
        assertEquals(DROP, filter.decide(ACTION_MOVE, covered = false))
        assertEquals(DROP, filter.decide(ACTION_UP, covered = false))
    }

    @Test
    fun `a gesture covered halfway is cancelled once then dropped`() {
        assertEquals(PASS, filter.decide(ACTION_DOWN, covered = false))
        assertEquals(PASS, filter.decide(ACTION_MOVE, covered = false))
        assertEquals(CANCEL_THEN_DROP, filter.decide(ACTION_MOVE, covered = true))
        assertEquals(DROP, filter.decide(ACTION_MOVE, covered = true))
        assertEquals(DROP, filter.decide(ACTION_MOVE, covered = false))
        assertEquals(DROP, filter.decide(ACTION_UP, covered = false))
    }

    @Test
    fun `a lift that arrives covered is turned into a cancel so the button does not fire`() {
        assertEquals(PASS, filter.decide(ACTION_DOWN, covered = false))
        assertEquals(CANCEL_THEN_DROP, filter.decide(ACTION_UP, covered = true))
        // The cancel ended the gesture; the next one starts fresh.
        assertEquals(PASS, filter.decide(ACTION_DOWN, covered = false))
    }

    @Test
    fun `input comes back on the first touch after the sensor clears`() {
        assertEquals(DROP, filter.decide(ACTION_DOWN, covered = true))
        assertEquals(DROP, filter.decide(ACTION_UP, covered = true))
        assertEquals(PASS, filter.decide(ACTION_DOWN, covered = false))
        assertEquals(PASS, filter.decide(ACTION_UP, covered = false))
    }

    @Test
    fun `a second finger on a swallowed gesture stays swallowed`() {
        assertEquals(DROP, filter.decide(ACTION_DOWN, covered = true))
        assertEquals(DROP, filter.decide(ACTION_POINTER_DOWN, covered = false))
        assertEquals(DROP, filter.decide(ACTION_CANCEL, covered = false))
        assertEquals(PASS, filter.decide(ACTION_DOWN, covered = false))
    }
}
