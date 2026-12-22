package io.github.youtopia.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/** As wide as its content. @property short takes the place of [full] when there's no room for it */
class ActionButton(val short: @Composable () -> Unit, val full: @Composable () -> Unit)

/**
 * Buttons that fill the row: [main] takes what the [others] and the round [last] one leave. It stays the widest, and
 * at least [leastMain] wide or as wide as its content. For that the others get short, from the end. All are equally high.
 */
@Composable
fun ActionRow(
    main: @Composable () -> Unit,
    leastMain: Dp,
    others: List<ActionButton>,
    gap: Dp,
    modifier: Modifier = Modifier,
    last: @Composable () -> Unit,
) = Layout(listOf(main, last) + others.map { it.full } + others.map { it.short }, modifier) { measurables, constraints ->
    val (mainButton, lastButton) = measurables.take(2).map { it.single() }
    val full = measurables.drop(2).take(others.size).map { it.single() }
    val short = measurables.drop(2 + others.size).map { it.single() }

    val space = gap.roundToPx()
    val height = (full + mainButton + lastButton).maxOf { it.minIntrinsicHeight(Constraints.Infinity) }
    val room = constraints.maxWidth - height - space * (others.size + 1)
    val least = maxOf(leastMain.roundToPx(), mainButton.maxIntrinsicWidth(Constraints.Infinity))
    val fullWidths = full.map { it.maxIntrinsicWidth(Constraints.Infinity) }
    val shortWidths = short.map { it.maxIntrinsicWidth(Constraints.Infinity) }
    val inFull = fittingInFull(room, least, fullWidths, shortWidths)
    val widths = fullWidths.take(inFull) + shortWidths.drop(inFull)

    val placeables = buildList {
        add(mainButton.measure(Constraints.fixed((room - widths.sum()).coerceAtLeast(least), height)))
        (full.take(inFull) + short.drop(inFull)).forEachIndexed { i, it -> add(it.measure(Constraints.fixed(widths[i], height))) }
        add(lastButton.measure(Constraints.fixed(height, height)))
    }
    layout(constraints.maxWidth, height) {
        var x = 0
        placeables.forEach {
            it.placeRelative(x, 0)
            x += it.width + space
        }
    }
}

/** How many of the buttons, from the first one, can be [full] so that the [least] is left of the [room], and no less than any of them has. */
internal fun fittingInFull(room: Int, least: Int, full: List<Int>, short: List<Int>): Int =
    (full.size downTo 1).firstOrNull { count ->
        val shown = full.take(count)
        room - shown.sum() - short.drop(count).sum() >= maxOf(least, shown.max())
    } ?: 0
