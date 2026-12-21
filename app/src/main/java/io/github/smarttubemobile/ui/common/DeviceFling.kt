package io.github.smarttubemobile.ui.common

import android.content.Context
import android.widget.OverScroller
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withCompositionLocal
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Lists glide on after a swipe as far as those of other apps on the same device. Compose has a copy of Android's
 * original formula and doesn't see it if the manufacturer has changed the friction, so the device is asked for the
 * distance. Only the friction is taken from it: it's still Compose that moves the list, in step with the frames.
 */
@Composable
fun rememberDeviceFling(): FlingBehavior {
    val context = LocalContext.current
    val density = LocalDensity.current
    val friction = remember(context, density) { frictionOfDevice(density) { deviceDistance(context, it) } }
    if (friction == 1f) return ScrollableDefaults.flingBehavior()
    // The glide uses the density for nothing but the friction, which is proportional to it.
    return withCompositionLocal(LocalDensity provides Density(density.density * friction, density.fontScale)) {
        ScrollableDefaults.flingBehavior()
    }
}

/** How far the device's own lists glide after a swipe of [velocity] pixels per second. */
internal fun deviceDistance(context: Context, velocity: Int, scroller: OverScroller = OverScroller(context)): Int {
    scroller.fling(0, 0, 0, velocity, 0, 0, Int.MIN_VALUE, Int.MAX_VALUE)
    return scroller.finalY.also { scroller.abortAnimation() }
}

/** The friction compared to the usual one, 1 if it's the same or if the distances make no sense. */
internal fun frictionOfDevice(density: Density, distance: (velocity: Int) -> Int): Float {
    val usual = splineBasedDecay<Float>(density)
    val ratio = SwipesDp.map { swipe ->
        val velocity = (swipe * density.density).roundToInt()
        distance(velocity) / usual.calculateTargetValue(0f, velocity.toFloat())
    }.average().toFloat()
    if (ratio !in SaneRatios || abs(ratio - 1f) < 0.03f) return 1f
    return ratio.pow(1f - DecelerationRate)
}

/** Speeds of a gentle, a usual and a hard swipe, dp per second. */
private val SwipesDp = listOf(1000, 3000, 7000)

private val SaneRatios = 0.4f..2.5f

/** The same in OverScroller and in Compose: the distance is proportional to friction ^ (-1 / (rate - 1)). */
private val DecelerationRate = (ln(0.78) / ln(0.9)).toFloat()
