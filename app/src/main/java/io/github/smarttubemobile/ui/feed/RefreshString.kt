package io.github.smarttubemobile.ui.feed

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.ui.touch.Touch
import io.github.smarttubemobile.ui.touch.play
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * A feed that's loaded anew when pulled down. What's pulled is a string over it: let go, it rings until the videos are
 * there.
 *
 * @param gridState of the feed inside, which the string scrolls along with
 * @param contentPadding of the feed inside: the string is under what floats at the top
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshStringBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    content: @Composable () -> Unit,
) {
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
        state = pull,
        indicator = {
            val direction = LocalLayoutDirection.current
            RefreshString(
                pull = pull,
                isRefreshing = isRefreshing,
                modifier = Modifier
                    .padding(
                        start = contentPadding.calculateStartPadding(direction) + 16.dp,
                        top = contentPadding.calculateTopPadding(),
                        end = contentPadding.calculateEndPadding(direction) + 16.dp,
                    )
                    .graphicsLayer {
                        if (gridState.firstVisibleItemIndex > 0) alpha = 0f
                        translationY = -gridState.firstVisibleItemScrollOffset.toFloat()
                    },
            )
        },
    ) {
        Box(Modifier.offset { IntOffset(0, (Room.toPx() * pull.distanceFraction).roundToInt()) }) { content() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefreshString(pull: PullToRefreshState, isRefreshing: Boolean, modifier: Modifier) {
    // 1 while the finger holds the string. Let go, it swings to both sides of 0.
    val bend = remember { Animatable(if (isRefreshing) 0f else 1f) }
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) launch { bend.animateTo(0f, spring(dampingRatio = 0.12f, stiffness = 900f)) }
        // Without animations in the phone's settings it's just a line.
        val isStill = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        var last = withFrameNanos { it }
        while (isRefreshing || pull.distanceFraction > 0f) withFrameNanos {
            if (!isStill) seconds += (it - last) / 1e9f
            last = it
        }
        bend.snapTo(1f)
        seconds = 0f
    }

    val isEnough by remember { derivedStateOf { pull.distanceFraction >= 1f } }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(isEnough) { if (isEnough && !isRefreshing) haptic.play(Touch.Threshold) }
    val brightness by animateFloatAsState(if (isEnough || isRefreshing) 1f else 0.5f)
    val color = MaterialTheme.colorScheme.primary
    val path = remember { Path() }
    Canvas(modifier.fillMaxWidth().height(Room).then(if (isRefreshing) Modifier.progressSemantics() else Modifier)) {
        val pulled = pull.distanceFraction
        if (pulled <= 0f) return@Canvas
        val rest = size.height * 0.45f * pulled
        val sag = size.height * 0.4f * pulled * bend.value
        val ripple = RippleHeight.toPx() * loudness(seconds) * sin(seconds * RIPPLE_SPEED)
        path.rewind()
        for (i in 0..STEPS) {
            val x = i / STEPS.toFloat()
            val y = rest + sag * 4 * x * (1 - x) + ripple * sin(PI.toFloat() * x) * sin(PI.toFloat() * RIPPLES * x)
            if (i == 0) path.moveTo(0f, y) else path.lineTo(size.width * x, y)
        }
        drawPath(
            path = path,
            color = color,
            alpha = brightness * pulled.coerceAtMost(1f),
            style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** How strongly the string rings: it's plucked again and again, and falls silent each time. */
private fun loudness(seconds: Float): Float {
    val time = seconds % PLUCK_SECONDS
    return (1 - exp(-time * 20)) * exp(-time * 1.2f) * (1 - (time / PLUCK_SECONDS).pow(3))
}

/** Between the bars and the feed while it's being loaded. */
private val Room = 48.dp
private val RippleHeight = 18.dp
private const val RIPPLES = 5
private const val RIPPLE_SPEED = 26f
private const val PLUCK_SECONDS = 1.3f
private const val STEPS = 80
