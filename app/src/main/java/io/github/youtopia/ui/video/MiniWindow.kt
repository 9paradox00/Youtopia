package io.github.youtopia.ui.video

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The small window of a minimized video. It rests wherever it was left, at first in the bottom right corner, or behind a
 * side of the screen with only its edge in sight.
 */
@Stable
class MiniWindow(private val scope: CoroutineScope) {
    private var screen by mutableStateOf(Size.Zero)
    private var free by mutableStateOf(Rect.Zero)
    private var lowestNow by mutableFloatStateOf(0f)
    private var smallWidth by mutableFloatStateOf(0f)
    private var largeWidth by mutableFloatStateOf(0f)
    private var edge by mutableFloatStateOf(0f)

    /** Where it rests in the free room, from 0, left and top, to 1: it keeps to its side with another size or screen. */
    private var place by mutableStateOf(Offset(1f, 1f))

    /** From 0, the small size, to 1, the large one. */
    private var largeness by mutableFloatStateOf(0f)

    /** From where it rests. */
    private var shift by mutableStateOf(Offset.Zero)
    private var job: Job? = null

    var isHidden by mutableStateOf(false)
        private set
    val isHiddenAtRight: Boolean get() = isHidden && place.x == 1f
    var isMoving by mutableStateOf(false)
        private set

    private val size: Size get() = lerp(smallWidth, largeWidth, largeness).let { Size(it, it * 9 / 16) }

    /** Where it is on the screen. */
    val rect: Rect get() = Rect(restingPlace() + shift, size)

    /**
     * @param free where it may rest
     * @param lowestNow what it stays above for a while, like the keyboard, before it comes back
     * @param edge how much of it is left in sight when it's hidden
     */
    fun fit(screen: Size, free: Rect, lowestNow: Float, smallWidth: Float, largeWidth: Float, edge: Float) {
        this.screen = screen
        this.free = free
        this.lowestNow = lowestNow
        this.smallWidth = smallWidth
        this.largeWidth = largeWidth.coerceAtLeast(smallWidth)
        this.edge = edge
    }

    /** Follows the fingers. */
    fun move(pan: Offset, zoom: Float) {
        job?.cancel()
        isMoving = true
        val center = rect.center + pan
        if (largeWidth > smallWidth) {
            largeness = ((size.width * zoom - smallWidth) / (largeWidth - smallWidth)).coerceIn(0f, 1f)
        }
        shift += center - rect.center
    }

    /**
     * Stays where it was let go, or goes on to where it was thrown: further, behind a side, or down off the screen, which
     * closes it.
     */
    fun settle(velocity: Velocity, onClose: () -> Unit) {
        // A finger that puts it down is hardly ever quite still.
        val speed = Offset(velocity.x, velocity.y).takeIf { it.getDistance() > screen.minDimension * THROW_SCREENS } ?: Offset.Zero
        val from = rect
        val target = from.center + speed * THROW_SECONDS
        val isThrownDown = target.y > screen.height - from.height / 4 && speed.y >= abs(speed.x)
        if (isThrownDown) {
            animate(to = shift + Offset(0f, screen.height - from.top), speed) { onClose() }
            return
        }
        isHidden = target.x < 0 || target.x > screen.width
        val corner = target - Offset(from.width, from.height) / 2f
        place = Offset(
            x = if (isHidden) (if (target.x < 0) 0f else 1f) else part(corner.x - free.left, free.width - from.width) ?: place.x,
            y = part(corner.y - free.top, free.height - from.height) ?: place.y,
        )
        goToRest(from, speed)
    }

    fun toggleSize() {
        job?.cancel()
        isMoving = true
        val target = if (largeness < 0.5f) 1f else 0f
        job = scope.launch {
            try {
                animate(largeness, target, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ -> largeness = value }
            } finally {
                isMoving = false
            }
        }
    }

    /** Comes back from behind the side. */
    fun show() {
        val from = rect
        isHidden = false
        goToRest(from, Offset.Zero)
    }

    /** At rest at once, in sight. */
    fun reset() {
        job?.cancel()
        shift = Offset.Zero
        isHidden = false
        isMoving = false
    }

    private fun goToRest(from: Rect, speed: Offset) {
        shift = from.topLeft - restingPlace()
        animate(to = Offset.Zero, speed) {}
    }

    private fun animate(to: Offset, speed: Offset, onEnd: () -> Unit) {
        job?.cancel()
        isMoving = true
        job = scope.launch {
            try {
                animate(
                    typeConverter = Offset.VectorConverter,
                    initialValue = shift,
                    targetValue = to,
                    initialVelocity = speed,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = Offset(1f, 1f)),
                ) { value, _ -> shift = value }
                onEnd()
            } finally {
                isMoving = false
            }
        }
    }

    private fun restingPlace(): Offset {
        val x = when {
            isHiddenAtRight -> screen.width - edge
            isHidden -> edge - size.width
            else -> free.left + (free.width - size.width) * place.x
        }
        return Offset(x, minOf(free.top + (free.height - size.height) * place.y, lowestNow - size.height))
    }

    /** Null if there's no room to be anywhere else. */
    private fun part(from: Float, room: Float): Float? = if (room > 1f) (from / room).coerceIn(0f, 1f) else null

    private companion object {
        /** How long the throw would go on at its speed. */
        const val THROW_SECONDS = 0.2f

        /** Slower than this, in widths of the screen a second, it isn't thrown. */
        const val THROW_SCREENS = 0.6f
    }
}
