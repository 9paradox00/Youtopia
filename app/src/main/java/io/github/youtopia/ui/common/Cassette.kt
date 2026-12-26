package io.github.youtopia.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Something is on its way: a glass cassette whose tape runs from one reel to the other, and then it's turned over.
 *
 * @param isOverPicture over a video, whatever its colours, rather than over the background of the app
 */
@Composable
fun Cassette(modifier: Modifier = Modifier, width: Dp = 80.dp, isOverPicture: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (isOverPicture) Color.White else scheme.onSurface
    val time = rememberCassetteTime()
    Spacer(
        modifier.progressSemantics().size(width, width * (HEIGHT / WIDTH)).drawWithCache {
            cassette(time, ink, scheme.primaryContainer, scheme.primary, if (isOverPicture) 0.35f else 0f)
        },
    )
}

/** The same for buttons and beside a text, in one colour. */
@Composable
fun SmallCassette(modifier: Modifier = Modifier, width: Dp = 24.dp, color: Color = LocalContentColor.current) {
    val time = rememberCassetteTime()
    Spacer(
        modifier.progressSemantics().size(width, width * (HEIGHT / WIDTH)).drawWithCache {
            val line = Stroke(8f)
            val hub = Stroke(9f, cap = StrokeCap.Butt)
            onDrawBehind {
                inCassette {
                    drawRoundRect(color, Offset(5f, 5f), Size(WIDTH - 10, HEIGHT - 10), CornerRadius(18f), style = line)
                    for (x in SMALL_REELS) for (third in 0..2) {
                        drawArc(color, turn(time.value) + third * 120, 80f, useCenter = false, Offset(x - 12, MIDDLE - 12), Size(24f, 24f), style = hub)
                    }
                }
            }
        },
    )
}

/** Only read while drawing, so that nothing else is done anew with each frame. */
@Composable
private fun rememberCassetteTime(): State<Float> = rememberInfiniteTransition(label = "cassette")
    .animateFloat(0f, 1f, infiniteRepeatable(tween(LOOP_MS, easing = LinearEasing)), label = "tape")

private fun CacheDrawScope.cassette(time: State<Float>, ink: Color, light: Color, accent: Color, shade: Float): DrawResult {
    val corner = CornerRadius(13f)
    val body = Size(WIDTH - 2, HEIGHT - 2)
    val glass = Brush.linearGradient(
        0f to ink.copy(alpha = 0.32f), 0.5f to ink.copy(alpha = 0.10f), 1f to ink.copy(alpha = 0.18f),
        start = Offset.Zero, end = Offset(WIDTH, HEIGHT),
    )
    val edge = Brush.verticalGradient(listOf(ink.copy(alpha = 0.85f), ink.copy(alpha = 0.25f)), 0f, HEIGHT)
    val label = Brush.linearGradient(listOf(lerp(light, Color.White, 0.25f), accent), Offset(11f, 9f), Offset(109f, 55f))
    val dark = lerp(accent, Color.Black, 0.86f)
    val tape = lerp(dark, if (light.luminance() > accent.luminance()) light else accent, 0.42f)
    val window = Rect(Offset(25f, 25f), Size(70f, 24f))
    val round = CornerRadius(12f)
    val windowPath = Path().apply { addRoundRect(RoundRect(window, round)) }
    val foot = Path().apply {
        moveTo(31f, 76f)
        lineTo(36f, 62f)
        lineTo(84f, 62f)
        lineTo(89f, 76f)
    }
    val thin = Stroke(1.4f, join = StrokeJoin.Round)
    return onDrawBehind {
        val now = time.value
        inCassette {
            scale(facing(now), 1f, Offset(WIDTH / 2, HEIGHT / 2)) {
                if (shade > 0) drawRoundRect(Color.Black, Offset(1f, 1f), body, corner, alpha = shade)
                drawRoundRect(glass, Offset(1f, 1f), body, corner)
                drawRoundRect(edge, Offset(1f, 1f), body, corner, style = thin)
                drawRoundRect(label, Offset(11f, 9f), Size(98f, 46f), CornerRadius(8f))
                drawRoundRect(dark, Offset(42f, 14.5f), Size(36f, 4f), CornerRadius(2f), alpha = 0.5f)

                drawRoundRect(dark, window.topLeft, window.size, round)
                clipPath(windowPath) {
                    drawCircle(tape, FULL_REEL * leftTape(now), Offset(REELS.first(), REEL_Y))
                    drawCircle(tape, FULL_REEL * rightTape(now), Offset(REELS.last(), REEL_Y))
                }
                for (x in REELS) {
                    val center = Offset(x, REEL_Y)
                    drawCircle(Color.White, 7f, center)
                    for (tooth in 0..5) rotate(turn(now) + tooth * 60, center) {
                        drawRect(dark, Offset(x - 1, REEL_Y - 6.4f), Size(2f, 3.2f))
                    }
                    drawCircle(dark, 2.6f, center)
                }
                drawRoundRect(Color.White, window.topLeft, window.size, round, alpha = 0.5f, style = Stroke(1f))

                drawPath(foot, ink, alpha = 0.10f)
                drawPath(foot, ink, alpha = 0.45f, style = thin)
                for (x in HOLES) drawCircle(ink, 2f, Offset(x, 69.5f), alpha = 0.6f)
            }
        }
    }
}

/** Draws in the cassette's own measures, whatever the room for it. */
private inline fun DrawScope.inCassette(crossinline draw: DrawScope.() -> Unit) {
    val times = min(size.width / WIDTH, size.height / HEIGHT)
    withTransform({
        translate((size.width - WIDTH * times) / 2, (size.height - HEIGHT * times) / 2)
        scale(times, times, Offset.Zero)
    }) { draw() }
}

/** How much of a full reel is on the left, by its radius. Once the cassette is seen from the side, it's the other one. */
internal fun leftTape(time: Float) = if (time < SIDE) reel(1 - played(time)) else reel(1f)

internal fun rightTape(time: Float) = if (time < SIDE) reel(played(time)) else reel(0f)

/** As wide as it's seen while it's being turned over: 0 is from the side. */
internal fun facing(time: Float) = when {
    time < END -> 1f
    time < SIDE -> cos((time - END) / (SIDE - END) * HALF_PI)
    else -> cos((1 - time) / (1 - SIDE) * HALF_PI)
}

private fun played(time: Float) = (time / END).coerceAtMost(1f)

/** The tape is as long as its area on the reel. */
private fun reel(part: Float) = sqrt(EMPTY + (1 - EMPTY) * part)

/** Whole teeth in a loop, so that it goes on without a jump. */
private fun turn(time: Float) = -1200f * time

private const val WIDTH = 120f
private const val HEIGHT = 78f
private const val MIDDLE = HEIGHT / 2
private const val REEL_Y = 37f
private const val FULL_REEL = 18f
private val REELS = floatArrayOf(41f, 79f)
private val SMALL_REELS = floatArrayOf(39f, 81f)
private val HOLES = floatArrayOf(47f, 73f)

private const val LOOP_MS = 5_000
/** Parts of the loop: the tape comes to its end, the cassette is seen from the side. */
private const val END = 0.84f
private const val SIDE = 0.92f
private const val EMPTY = 0.31f
private const val HALF_PI = (Math.PI / 2).toFloat()
