package com.sysadmindoc.alarmclock.util

import android.view.MotionEvent

/**
 * Decides what the ringing screen does with each touch while "Ignore taps
 * while covered" is on. A phone ringing in a pocket or under bedding can take
 * a body press for a tap on Stop or Snooze, so touches are dropped while the
 * proximity sensor reads covered.
 *
 * Whole gestures are kept together. A press that starts covered is dropped to
 * its end even if the sensor clears halfway, and a press already under way
 * when the sensor gets covered is cancelled once, so a button never stays
 * pressed or fires from half a gesture.
 */
class CoveredTouchFilter {

    enum class Decision { PASS, DROP, CANCEL_THEN_DROP }

    private var passing = false
    private var swallowing = false

    fun decide(actionMasked: Int, covered: Boolean): Decision {
        val ends = actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL
        if (actionMasked == MotionEvent.ACTION_DOWN) {
            passing = !covered
            swallowing = covered
            return if (covered) Decision.DROP else Decision.PASS
        }
        if (swallowing) {
            if (ends) swallowing = false
            return Decision.DROP
        }
        if (passing && covered) {
            passing = false
            swallowing = !ends
            return Decision.CANCEL_THEN_DROP
        }
        if (ends) passing = false
        return Decision.PASS
    }
}
