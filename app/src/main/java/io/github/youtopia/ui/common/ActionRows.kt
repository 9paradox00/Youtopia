package io.github.youtopia.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * Buttons one after another, the last one at the far edge. What doesn't fit goes to further rows.
 *
 * @param short take the places of as many of the last buttons, one after another from the end, until all fit into one row
 */
@Composable
fun ActionRows(
    gap: Dp,
    modifier: Modifier = Modifier,
    short: @Composable () -> Unit,
    content: @Composable () -> Unit,
) =
    Layout(listOf(content, short), modifier) { (all, shorts), constraints ->
        val space = gap.roundToPx()
        val width = constraints.maxWidth
        fun List<Measurable>.fit() = sumOf { it.maxIntrinsicWidth(Constraints.Infinity) } + space * (size - 1) <= width
        val variants = (0..shorts.size).map { all.dropLast(1 + it) + shorts.takeLast(it) + all.last() }
        val buttons = variants.firstOrNull { it.fit() } ?: variants.last()
        val rows = mutableListOf<MutableList<Pair<Measurable, Int>>>()
        for (button in buttons) {
            val wanted = button.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(width)
            val row = rows.lastOrNull()?.takeIf { row -> row.sumOf { it.second + space } + wanted <= width }
            if (row != null) row += button to wanted else rows += mutableListOf(button to wanted)
        }
        val placeables = rows.map { row ->
            // An icon alone is lower than large text.
            val height = row.maxOf { (button, wanted) -> button.minIntrinsicHeight(wanted) }
            val free = width - row.sumOf { it.second } - space * (row.size - 1)
            row.map { (button, wanted) ->
                // An icon at the edge stays round if there's room.
                val own = if (button === buttons.last()) maxOf(wanted, minOf(height, wanted + free)) else wanted
                button.measure(Constraints.fixedWidth(own).copy(minHeight = height))
            }
        }
        val heights = placeables.map { row -> row.maxOf { it.height } }
        layout(width, heights.sum() + space * (heights.size - 1).coerceAtLeast(0)) {
            var y = 0
            placeables.forEachIndexed { index, row ->
                var x = 0
                row.forEach {
                    val isLast = index == placeables.lastIndex && it === row.last()
                    it.placeRelative(if (isLast) width - it.width else x, y)
                    x += it.width + space
                }
                y += heights[index] + space
            }
        }
    }
