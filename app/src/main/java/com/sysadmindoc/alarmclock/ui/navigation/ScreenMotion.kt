package com.sysadmindoc.alarmclock.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

/** How one screen replaces another. */
internal data class ScreenMotion(
    val enter: EnterTransition,
    val exit: ExitTransition,
    val popEnter: EnterTransition,
    val popExit: ExitTransition
)

/** A slide and a fade, or a plain cut while motion is reduced. */
internal fun screenMotion(enabled: Boolean) = if (enabled) {
    ScreenMotion(
        enter = slideInHorizontally(initialOffsetX = { it / 4 }) + fadeIn(),
        exit = slideOutHorizontally(targetOffsetX = { -it / 6 }) + fadeOut(targetAlpha = 0.72f),
        popEnter = slideInHorizontally(initialOffsetX = { -it / 4 }) + fadeIn(),
        popExit = slideOutHorizontally(targetOffsetX = { it / 4 }) + fadeOut(targetAlpha = 0.72f)
    )
} else {
    ScreenMotion(EnterTransition.None, ExitTransition.None, EnterTransition.None, ExitTransition.None)
}
