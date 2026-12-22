package io.github.youtopia.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import kotlin.math.roundToInt

/**
 * How much of the window is taken from below by what comes up over a screen for a while: a sheet or a message. The
 * small window of a video, which floats over it all, makes way for them.
 */
@Stable
class TakenBottom {
    private val parts = mutableStateMapOf<Any, Int>()

    /** In pixels. */
    val height: Int get() = parts.values.maxOrNull() ?: 0

    internal fun take(part: Any, height: Int) {
        parts[part] = height
    }

    internal fun free(part: Any) {
        parts -= part
    }
}

/** Null where there's nothing to make way. */
val LocalTakenBottom = staticCompositionLocalOf<TakenBottom?> { null }

/** Takes the window from the top of this element down, as long as it [isShown]. */
@Composable
internal fun Modifier.takesBottom(isShown: Boolean = true): Modifier {
    val taken = LocalTakenBottom.current ?: return this
    val window = LocalWindowInfo.current.containerSize.height
    var height by remember { mutableIntStateOf(0) }
    if (isShown) DisposableEffect(taken, height) {
        val part = Any()
        taken.take(part, height)
        onDispose { taken.free(part) }
    }
    return onGloballyPositioned { height = window - it.positionInWindow().y.roundToInt() }
}
