package io.github.youtopia.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * @property weight how much of the row's width it gets, compared with the others
 * @property short takes its place when [full] doesn't fit into that width; null for one that then gets as much as it needs
 */
class ActionButton(val weight: Float, val short: (@Composable () -> Unit)? = null, val full: @Composable () -> Unit)

/** Buttons that fill the row together, and a square one after them. All are equally high. */
@Composable
fun ActionRow(buttons: List<ActionButton>, gap: Dp, modifier: Modifier = Modifier, square: @Composable () -> Unit) =
    Layout(buttons.map { it.full } + buttons.map { it.short ?: {} } + square, modifier) { measurables, constraints ->
        val full = measurables.take(buttons.size).map { it.single() }
        val short = measurables.drop(buttons.size).take(buttons.size).map { it.singleOrNull() }
        val last = measurables.last().single()

        val space = gap.roundToPx()
        val height = (full + last).maxOf { it.minIntrinsicHeight(Constraints.Infinity) }
        val needed = full.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val widths = shares(
            constraints.maxWidth - height - space * buttons.size,
            buttons.map { it.weight },
            least = short.mapIndexed { i, it -> it?.maxIntrinsicWidth(Constraints.Infinity) ?: needed[i] },
        )
        val placeables = widths.mapIndexed { i, width ->
            val button = short[i]?.takeIf { needed[i] > width } ?: full[i]
            button.measure(Constraints.fixed(width, height))
        } + last.measure(Constraints.fixed(height, height))
        layout(constraints.maxWidth, height) {
            var x = 0
            placeables.forEach {
                it.placeRelative(x, 0)
                x += it.width + space
            }
        }
    }

/** Divides [width] by [weights], but gives none less than its [least]: the others then have less to share. */
internal fun shares(width: Int, weights: List<Float>, least: List<Int>): List<Int> {
    val fixed = mutableSetOf<Int>()
    while (true) {
        val free = weights.indices - fixed
        val left = (width - fixed.sumOf { least[it] }).coerceAtLeast(0)
        val weight = free.sumOf { weights[it].toDouble() }
        val tooSmall = free.filter { left * weights[it] / weight < least[it] }
        if (tooSmall.isNotEmpty()) {
            fixed += tooSmall
            continue
        }
        // Whole pixels, with none of them lost.
        var given = 0
        var weightSoFar = 0.0
        return weights.indices.map { i ->
            if (i in fixed) return@map least[i]
            weightSoFar += weights[i]
            val end = Math.round(left * weightSoFar / weight).toInt()
            (end - given).also { given = end }
        }
    }
}
