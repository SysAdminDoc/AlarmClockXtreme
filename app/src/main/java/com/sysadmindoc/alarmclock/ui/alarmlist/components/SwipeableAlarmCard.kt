package com.sysadmindoc.alarmclock.ui.alarmlist.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.motionSpec
import androidx.compose.ui.res.stringResource
import com.sysadmindoc.alarmclock.R
import kotlin.math.roundToInt

/** How far across its own width the card has to be for letting go to delete it. */
private const val DELETE_AT = 0.5f

/**
 * Wraps content with a swipe toward the start edge that deletes it.
 *
 * Only letting go past [DELETE_AT] deletes, which is when the card says
 * "Release to delete". Material's SwipeToDismissBox also took any quick flick,
 * and deleted at the halfway point with the finger still down, so dragging the
 * card back came too late.
 */
@Composable
fun SwipeableAlarmCard(
    /** Returns false when the delete was refused, which settles the card back. */
    onDelete: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var width by remember { mutableIntStateOf(0) }
    // Toward the start edge is negative in both reading directions.
    var offset by remember { mutableFloatStateOf(0f) }
    val willDelete by remember { derivedStateOf { width > 0 && -offset >= width * DELETE_AT } }
    val isSwiping by remember { derivedStateOf { offset != 0f } }
    val dragState = rememberDraggableState { delta ->
        offset = (offset + delta).coerceIn(-width.toFloat(), 0f)
    }
    val settleSpec = motionSpec(spring<Float>(stiffness = Spring.StiffnessMediumLow))
    // Runs as a drag, so a finger that catches the card stops it.
    suspend fun settleAt(target: Float) = dragState.drag {
        animate(offset, target, animationSpec = settleSpec) { value, _ -> dragBy(value - offset) }
    }

    Box(
        modifier = modifier
            .onSizeChanged { width = it.width }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
                onDragStopped = {
                    if (!willDelete) {
                        settleAt(0f)
                    } else {
                        settleAt(-width.toFloat())
                        if (!onDelete()) settleAt(0f)
                    }
                }
            )
    ) {
        val color by animateColorAsState(
            if (willDelete) AccentRed.copy(alpha = 0.86f) else Color.Transparent,
            label = stringResource(R.string.swipe_swipe_bg)
        )
        // Mid-swipe the label sits on the dark app background; once the
        // coral fill shows it switches to the theme's onError label.
        val labelColor by animateColorAsState(
            if (willDelete) MaterialTheme.colorScheme.onError else TextPrimary,
            label = "label_color"
        )
        val scale by animateFloatAsState(
            if (willDelete) 1.05f else 0.86f,
            animationSpec = motionSpec(spring()),
            label = "icon_scale"
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(12.dp))
                .background(color)
                .padding(end = 24.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            // v1.7.5: Only render the delete affordance when the user is
            // actively swiping. Otherwise the "Swipe to delete" text and
            // trash icon bleed through any semi-transparent foreground —
            // which is exactly how disabled alarm cards (alpha 0.55)
            // render — and look like a stuck swipe state.
            if (isSwiping) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (willDelete) stringResource(R.string.alarmlist_release_to_delete) else stringResource(R.string.alarmlist_swipe_to_delete),
                            color = labelColor,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.swipe_undo_available_right_after_removal),
                            color = labelColor.copy(alpha = 0.82f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Surface(
                        color = labelColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = stringResource(R.string.alarm_list_delete),
                            tint = labelColor,
                            modifier = Modifier
                                .padding(12.dp)
                                .scale(scale)
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(offset.roundToInt(), 0) }
                .fillMaxWidth()
                .padding(vertical = 1.dp)
        ) {
            content()
        }
    }
}
