package com.sysadmindoc.alarmclock.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Puts [flexible] beside [fixed] while that leaves [flexible] room for its
 * longest word and at least [minFlexibleFraction] of the width, and stacks the
 * two when it doesn't. [fixed] keeps its own width either way. [flexible] gets
 * the rest of the row side by side, or the whole width once stacked.
 * [fixedFirst] sets the order in both arrangements, and [besideAlignment]
 * lines the two up when they sit side by side.
 *
 * At the largest font size the ringing screen's "Dismiss locked" chip took most
 * of the card, so the alarm name, its status line and the date beside the clock
 * broke inside words, a few letters per line, and the header filled the screen.
 * The editor's rows cut their labels off the same way.
 */
@Composable
internal fun BesideOrBelow(
    fixedFirst: Boolean,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    stackedGap: Dp = 6.dp,
    minFlexibleFraction: Float = 0f,
    besideAlignment: Alignment.Vertical = Alignment.Top,
    fixed: @Composable () -> Unit,
    flexible: @Composable () -> Unit
) {
    Layout(contents = listOf(fixed, flexible), modifier = modifier) { (fixedParts, flexibleParts), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gapPx = gap.roundToPx()
        val fixedPlaceables = fixedParts.map { it.measure(loose) }
        val fixedWidth = fixedPlaceables.maxOfOrNull { it.width } ?: 0
        val fixedHeight = fixedPlaceables.sumOf { it.height }
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            fixedWidth + gapPx + (flexibleParts.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0)
        }
        val longestWord = flexibleParts.maxOfOrNull { it.minIntrinsicWidth(Constraints.Infinity) } ?: 0
        val room = if (fixedWidth == 0) width else width - fixedWidth - gapPx
        val beside = fixedWidth == 0 ||
            (room >= longestWord && room >= width * minFlexibleFraction)
        val flexibleWidth = (if (beside) room else width).coerceAtLeast(0)
        val flexiblePlaceables = flexibleParts.map {
            it.measure(loose.copy(minWidth = flexibleWidth, maxWidth = flexibleWidth))
        }
        val flexibleHeight = flexiblePlaceables.sumOf { it.height }
        val stackedGapPx = if (fixedHeight > 0 && flexibleHeight > 0) stackedGap.roundToPx() else 0
        val height = if (beside) {
            maxOf(fixedHeight, flexibleHeight)
        } else {
            fixedHeight + stackedGapPx + flexibleHeight
        }.coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(width, height) {
            fun stack(parts: List<Placeable>, x: Int, top: Int) {
                var y = top
                parts.forEach { part ->
                    part.placeRelative(x, y)
                    y += part.height
                }
            }
            if (beside) {
                val flexibleX = if (fixedFirst && fixedWidth > 0) fixedWidth + gapPx else 0
                val fixedX = if (fixedFirst) 0 else width - fixedWidth
                stack(fixedPlaceables, fixedX, besideAlignment.align(fixedHeight, height))
                stack(flexiblePlaceables, flexibleX, besideAlignment.align(flexibleHeight, height))
            } else if (fixedFirst) {
                stack(fixedPlaceables, 0, 0)
                stack(flexiblePlaceables, 0, fixedHeight + stackedGapPx)
            } else {
                // Under the text, the fixed part keeps to the end side it had beside it.
                stack(flexiblePlaceables, 0, 0)
                stack(fixedPlaceables, width - fixedWidth, flexibleHeight + stackedGapPx)
            }
        }
    }
}
