package com.sysadmindoc.alarmclock.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Whether a screen reader has taken over touch, now and each time that changes. */
internal fun Context.touchExploration(): Flow<Boolean> = callbackFlow {
    val manager = getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    val listener = AccessibilityManager.TouchExplorationStateChangeListener { trySend(it) }
    manager?.addTouchExplorationStateChangeListener(listener)
    trySend(isTouchExplorationOn())
    awaitClose { manager?.removeTouchExplorationStateChangeListener(listener) }
}.conflate()

private fun Context.isTouchExplorationOn(): Boolean =
    (getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true

@Composable
internal fun touchExplorationOn(): Boolean {
    val context = LocalContext.current
    val initial = remember(context) { context.isTouchExplorationOn() }
    val changes = remember(context) { context.touchExploration() }
    return changes.collectAsState(initial).value
}

/**
 * Has a screen reader say [text] when this appears and again whenever it changes.
 *
 * Compose reports changes only on a node that was already there, so a live
 * region that shows up with its words in place is never read out. The words
 * follow a moment later instead.
 */
@Composable
internal fun Modifier.readAloud(text: String): Modifier {
    var spoken by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(text) {
        if (spoken == null) delay(READ_ALOUD_DELAY_MS)
        spoken = text
    }
    return semantics(mergeDescendants = true) {
        liveRegion = LiveRegionMode.Polite
        spoken?.let { contentDescription = it }
    }
}

/** Longer than the 100 ms Compose gathers accessibility changes for. */
internal const val READ_ALOUD_DELAY_MS = 250L
