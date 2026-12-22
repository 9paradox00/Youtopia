package io.github.youtopia.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * Buttons in rows that are filled from edge to edge: each gets as much as its text needs and an equal part of what's
 * left. A row that would have to grow too much for that keeps the buttons as they are.
 *
 * @param short take the places of as many of the last buttons, one after another from the end, until all fit into one row
 * @param whole how many buttons at the very end stay as they are, the short ones come before them
 */
@Composable
fun FilledRows(
    gap: Dp,
    modifier: Modifier = Modifier,
    whole: Int = 0,
    short: @Composable () -> Unit,
    content: @Composable () -> Unit,
) =
    Layout(listOf(content, short), modifier) { (all, shorts), constraints ->
        val space = gap.roundToPx()
        val width = constraints.maxWidth
        fun List<Measurable>.fit() = sumOf { it.maxIntrinsicWidth(Constraints.Infinity) } + space * (size - 1) <= width
        val variants = (0..shorts.size).map { all.dropLast(whole + it) + shorts.takeLast(it) + all.takeLast(whole) }
        val buttons = variants.firstOrNull { it.fit() } ?: variants.last()
        val rows = mutableListOf<MutableList<Pair<Measurable, Int>>>()
        for (button in buttons) {
            val wanted = button.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(width)
            val row = rows.lastOrNull()?.takeIf { row -> row.sumOf { it.second + space } + wanted <= width }
            if (row != null) row += button to wanted else rows += mutableListOf(button to wanted)
        }
        val placeables = rows.map { row ->
            val free = width - row.sumOf { it.second } - space * (row.size - 1)
            val extra = if (free > width * MAX_GROWTH) 0 else free / row.size
            // An icon alone is lower than large text.
            val height = row.maxOf { (button, wanted) -> button.minIntrinsicHeight(wanted + extra) }
            row.map { (button, wanted) -> button.measure(Constraints.fixedWidth(wanted + extra).copy(minHeight = height)) }
        }
        val heights = placeables.map { row -> row.maxOf { it.height } }
        layout(width, heights.sum() + space * (heights.size - 1).coerceAtLeast(0)) {
            var y = 0
            placeables.forEachIndexed { index, row ->
                var x = 0
                row.forEach {
                    it.placeRelative(x, y)
                    x += it.width + space
                }
                y += heights[index] + space
            }
        }
    }

private const val MAX_GROWTH = 0.4f
