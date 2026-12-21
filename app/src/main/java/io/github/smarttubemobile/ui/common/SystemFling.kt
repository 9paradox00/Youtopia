package io.github.smarttubemobile.ui.common

import android.content.Context
import android.widget.OverScroller
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Lists glide on after a swipe as those of other apps on the same phone: moved by its own [OverScroller], which
 * RecyclerView uses too and manufacturers may tune. Compose instead has a copy of Android's original formula.
 */
@Composable
fun rememberSystemFling(): FlingBehavior {
    val context = LocalContext.current
    return remember(context) { SystemFling(context) }
}

private class SystemFling(private val context: Context) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) < 1f) return initialVelocity
        val scroller = OverScroller(context)
        scroller.fling(0, 0, 0, initialVelocity.roundToInt(), 0, 0, Int.MIN_VALUE, Int.MAX_VALUE)
        var position = 0
        while (true) {
            withFrameNanos {}
            if (!scroller.computeScrollOffset()) return 0f
            val delta = (scroller.currY - position).toFloat()
            position = scroller.currY
            // The end of the list takes over what's left of the speed.
            if (abs(delta - scrollBy(delta)) > 0.5f) return scroller.currVelocity * initialVelocity.sign
        }
    }
}
