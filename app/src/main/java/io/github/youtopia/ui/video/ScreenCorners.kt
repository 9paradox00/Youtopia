package io.github.youtopia.ui.video

import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * What's to be left free along the edges so that the round corners of the screen don't cut the round buttons in them.
 *
 * See https://developer.android.com/develop/ui/views/layout/insets/rounded-corners
 *
 * @param size of a button
 * @param gap how far it is from the edges anyway, and will be from the curve
 */
@Composable
fun screenCornerInsets(size: Dp, gap: Dp): WindowInsets {
    val view = LocalView.current
    val window = LocalWindowInfo.current.containerSize
    // The largest one for all of them: what faces each other stays symmetrical, however the phone is turned.
    val screenRadius = remember(view, window) {
        // Older ones don't tell.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@remember 0
        val insets = view.rootWindowInsets
        listOf(
            RoundedCorner.POSITION_TOP_LEFT,
            RoundedCorner.POSITION_TOP_RIGHT,
            RoundedCorner.POSITION_BOTTOM_LEFT,
            RoundedCorner.POSITION_BOTTOM_RIGHT,
        ).maxOf { insets?.getRoundedCorner(it)?.radius ?: 0 }
    }
    val inset = with(LocalDensity.current) { cornerInset(screenRadius.toFloat(), size.toPx() / 2, gap.toPx()) }
    return WindowInsets(inset, inset, inset, inset)
}

/** How much further from both edges a circle has to be to keep the [gap] to the curve as well. */
fun cornerInset(screenRadius: Float, radius: Float, gap: Float): Int =
    ceil((screenRadius - radius - gap).coerceAtLeast(0f) * (1 - 1 / sqrt(2f))).toInt()
