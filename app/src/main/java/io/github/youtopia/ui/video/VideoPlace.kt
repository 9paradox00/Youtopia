package io.github.youtopia.ui.video

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where the picture is: on the video's own screen, in the small window, or on the way between them. */
@Stable
class VideoPlace(isMinimized: Boolean, private val scope: CoroutineScope) {
    val mini = MiniWindow(scope)

    /** Its place on the video's own screen, or the whole window. */
    var full by mutableStateOf(Rect.Zero)
    var fillsWindow by mutableStateOf(false)

    private var minimizing by mutableFloatStateOf(if (isMinimized) 1f else 0f)

    /** From 0, on the video's own screen, to 1, in the small window. */
    val minimized: Float get() = if (fillsWindow) 0f else minimizing

    /** Whether it's on the way between the two. */
    val isBetween: Boolean get() = minimized > 0f && minimized < 1f

    /** How far the picture is pulled up or down on its way into full screen or out of it, in pixels. */
    var pull by mutableFloatStateOf(0f)
        private set
    private var job: Job? = null

    val rect: Rect
        get() {
            val pulled = if (pull == 0f) 0f else (pull / (full.height / 2)).coerceIn(-1f, 1f)
            if (pulled == 0f) return lerp(full, mini.rect, minimized)
            // Full screen is up from the video's screen, and that is down from full screen.
            val scale = 1 + abs(pulled) * if (fillsWindow) -0.12f else 0.1f
            val size = full.size * scale
            return Rect(full.center - Offset(size.width / 2, size.height / 2 - pulled * full.height * 0.08f), size)
        }

    /** Follows the finger towards the small window. */
    fun minimizeBy(pixels: Float, wholeWay: Float) {
        job?.cancel()
        minimizing = (minimizing + pixels / wholeWay).coerceIn(0f, 1f)
    }

    fun pullBy(pixels: Float) {
        job?.cancel()
        pull += pixels
    }

    /** Goes the rest of the way. */
    fun settle(isMinimized: Boolean) {
        job?.cancel()
        job = scope.launch {
            launch { animate(pull, 0f, animationSpec = spring(stiffness = Spring.StiffnessMedium)) { value, _ -> pull = value } }
            animate(minimizing, if (isMinimized) 1f else 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                minimizing = value.coerceIn(0f, 1f)
            }
            if (!isMinimized) mini.reset()
        }
    }

    fun endPull() {
        job?.cancel()
        pull = 0f
    }
}

@Composable
fun rememberVideoPlace(isMinimized: Boolean): VideoPlace {
    val scope = rememberCoroutineScope()
    // A video just opened grows out of the small window, one brought back with the app is in its place at once.
    var isNew by rememberSaveable { mutableStateOf(true) }
    return remember { VideoPlace(isMinimized || isNew, scope).also { isNew = false } }
}
